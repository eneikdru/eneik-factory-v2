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
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test that drives the real {@code scripts/audit_pr.py} against a seeded leaking tree.
 *
 * <p>Asserts the PR step is refused and the process exit code is non-zero. The script is invoked
 * as a subprocess so the assertion is on the real exit code, not on a mocked return value
 * (Tarski: the PASS is true only if the condition really holds in the run).
 */
class AuditPrLeakRefusalIT {

    private static final String INJECTED_TOKEN = "injected-blocked-token-" + "fixture";

    @Test
    @EnabledIf("isPythonAvailable")
    void auditPrRefusesSeededLeakingTree(@TempDir Path tempDir) throws Exception {
        Path repoRoot = Path.of("").toAbsolutePath();
        Path auditScript = repoRoot.resolve("scripts/audit_pr.py");
        assertTrue(Files.exists(auditScript), "scripts/audit_pr.py must exist");

        String blockedHash = sha256Hex(INJECTED_TOKEN);

        Path seededTree = tempDir.resolve("seeded");
        Files.createDirectories(seededTree);
        Files.writeString(
                seededTree.resolve("blocked_hashes.json"),
                "{\"blocked_hashes\": [\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);
        Files.writeString(
                seededTree.resolve("leaking.txt"),
                "prefix " + INJECTED_TOKEN + " suffix",
                StandardCharsets.UTF_8);

        ProcessBuilder builder =
                new ProcessBuilder(
                        "python3",
                        auditScript.toString(),
                        "--root",
                        seededTree.toString(),
                        "--blocked-hashes",
                        seededTree.resolve("blocked_hashes.json").toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);

        assertTrue(finished, "audit_pr.py must terminate within the timeout");
        assertNotEquals(
                0,
                process.exitValue(),
                "audit_pr.py must refuse a leaking tree with a non-zero exit code; output: "
                        + output);
        assertTrue(
                output.contains(blockedHash),
                "refusal output must name the offending hash; output: " + output);
    }

    static boolean isPythonAvailable() {
        try {
            Process p = new ProcessBuilder("python3", "--version").start();
            return p.waitFor(30, TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (IOException | InterruptedException e) {
            return false;
        }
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
