package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test that drives the real scripts/entity_leak_guard.py against a seeded
 * leaking tree. The gate must refuse: the process exit code must be non-zero.
 *
 * <p>If python3 is unavailable in the environment the test is skipped rather than
 * silently passing - a skipped test is not a green test.
 */
class EntityLeakGuardScriptIntegrationTest {

    private static final Path SCRIPT = Path.of("scripts", "entity_leak_guard.py");

    @Test
    @DisplayName("audit gate refuses a seeded leaking tree with a non-zero exit code")
    void gateRefusesSeededLeak(@TempDir Path tempDir) throws Exception {
        assumeTrue(Files.exists(SCRIPT), "entity_leak_guard.py must exist for the integration test");
        assumeTrue(pythonAvailable(), "python3 is required to drive the real guard script");

        String injectedToken = "integration-leak-" + Long.toHexString(20261129L);
        String injectedHash = sha256Hex(injectedToken);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes,
                "{\"blocked_hashes\": [\"" + injectedHash + "\"]}", StandardCharsets.UTF_8);

        Path seededTree = tempDir.resolve("tree");
        Files.createDirectories(seededTree);
        Files.writeString(seededTree.resolve("leaking.txt"),
                "prefix\n" + injectedToken + "\nsuffix\n", StandardCharsets.UTF_8);

        ProcessBuilder builder = new ProcessBuilder(
                "python3", SCRIPT.toString(),
                "--root", seededTree.toString(),
                "--blocked-hashes", blockedHashes.toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
        }
        assertTrue(finished, "Guard script must terminate within 60 seconds");

        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertNotEquals(0, process.exitValue(),
                "Guard must exit non-zero on a seeded leak; output was: " + output);
    }

    private static boolean pythonAvailable() {
        try {
            Process p = new ProcessBuilder("python3", "--version").redirectErrorStream(true).start();
            boolean done = p.waitFor(15, TimeUnit.SECONDS);
            return done && p.exitValue() == 0;
        } catch (IOException | InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
