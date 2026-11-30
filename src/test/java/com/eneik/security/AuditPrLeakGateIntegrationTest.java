package com.eneik.security;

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
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test: drive scripts/audit_pr.py against a seeded leaking tree and assert the PR
 * step is refused with a non-zero exit code.
 *
 * <p>Enabled only when python3 is available on the runner; the test is skipped (not silently
 * passed) otherwise, so a missing interpreter is visible in the CI log.
 */
class AuditPrLeakGateIntegrationTest {

    private static final String SEED = "eneik-falsification-seed-0001";

    @Test
    @EnabledIf("com.eneik.security.AuditPrLeakGateIntegrationTest#pythonAvailable")
    void auditPrRefusesSeededLeakingTree(@TempDir Path tempDir) throws Exception {
        Path script = Path.of("scripts", "audit_pr.py");
        assertTrue(Files.isRegularFile(script), "scripts/audit_pr.py must exist");

        String blockedToken = "blocked-" + sha256Hex(SEED).substring(0, 16);
        String blockedHash = sha256Hex(blockedToken);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked\": [\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);

        Path tree = tempDir.resolve("tree");
        Files.createDirectories(tree.resolve("src"));
        Files.writeString(
                tree.resolve("src/leak.txt"),
                "leaked " + blockedToken + " here",
                StandardCharsets.UTF_8);

        ProcessBuilder pb = new ProcessBuilder(
                "python3",
                script.toString(),
                "--root",
                tree.toString(),
                "--blocked-hashes",
                blockedHashes.toString());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
        }

        assertTrue(finished, "audit_pr.py must terminate within 60s");
        assertNotEquals(0, process.exitValue(), "audit_pr.py must refuse a leaking tree");
        assertTrue(
                output.contains(blockedHash),
                "audit output must name the blocked hash, got: " + output);
    }

    static boolean pythonAvailable() {
        try {
            Process p = new ProcessBuilder("python3", "--version").redirectErrorStream(true).start();
            return p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (IOException | InterruptedException e) {
            return false;
        }
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
