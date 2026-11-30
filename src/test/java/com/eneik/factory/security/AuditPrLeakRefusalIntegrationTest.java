package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test: drive the PR audit entry point against a seeded leaking tree and prove the PR
 * step is refused with a non-zero exit code.
 *
 * <p>This is the end-to-end falsification of the wiring requirement: the leak guard must be a hard
 * blocking gate inside the audit, not an advisory check whose failure is swallowed.
 */
class AuditPrLeakRefusalIntegrationTest {

    private static final String AUDIT_SCRIPT = "scripts/audit_pr.py";

    @TempDir
    Path tempDir;

    @Test
    void auditRefusesPullRequestWhenSeededTreeLeaksABlockedToken() throws Exception {
        Path auditScript = Path.of(AUDIT_SCRIPT).toAbsolutePath();
        assertTrue(Files.exists(auditScript), "audit script must exist at " + auditScript);

        String syntheticToken = "seeded-leak-token-" + System.nanoTime();
        String blockedHash = sha256Hex(syntheticToken);

        Path repoRoot = tempDir.resolve("seeded-repo");
        Files.createDirectories(repoRoot.resolve("src"));
        Files.writeString(
                repoRoot.resolve("src/leaking.txt"),
                "harmless prefix " + syntheticToken + " harmless suffix",
                StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked_hashes\": [\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);

        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                auditScript.toString(),
                "--root",
                repoRoot.toAbsolutePath().toString(),
                "--blocked-hashes",
                blockedHashes.toAbsolutePath().toString());
        builder.redirectErrorStream(true);
        builder.environment().put("PYTHONIOENCODING", "utf-8");

        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
        }
        assertTrue(finished, "audit run must terminate within 120s");

        assertNotEquals(
                0,
                process.exitValue(),
                "audit must refuse the PR step on a leaking tree, got output: " + output);
        assertTrue(
                output.contains(blockedHash),
                "audit output must name the offending hash, got: " + output);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available", e);
        }
    }
}
