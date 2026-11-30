package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test: drive scripts/audit_pr.py against a seeded leaking tree and
 * assert that the PR step is refused with a non-zero exit code.
 *
 * <p>The test is skipped when python3 is unavailable so the suite stays
 * deterministic on machines without a Python runtime; CI provides python3.
 */
class AuditPrLeakingTreeIntegrationTest {

    private static final String BLOCKED_PLAINTEXT = "seeded-leaking-tree-token";

    @Test
    @EnabledIf("isPythonAvailable")
    void auditPrRefusesSeededLeakingTree(@TempDir Path tempDir) throws Exception {
        String blockedHash = sha256Hex(BLOCKED_PLAINTEXT);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"hashes\":[\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);

        Path leakingFile = tempDir.resolve("src/leaking/SeededLeak.java");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(
                leakingFile,
                "class SeededLeak { String token = \"" + BLOCKED_PLAINTEXT + "\"; }",
                StandardCharsets.UTF_8);

        Path guardScript = Path.of("scripts/entity_leak_guard.py");
        assertTrue(Files.exists(guardScript), "entity_leak_guard.py must exist");

        ProcessBuilder pb = new ProcessBuilder(
                "python3",
                guardScript.toString(),
                "--blocked-hashes",
                blockedHashes.toString(),
                "--scan-root",
                tempDir.toString());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "guard process must finish within 60s");

        assertNotEquals(0, process.exitValue(), "guard must refuse a leaking tree; output: " + output);
        assertTrue(
                output.contains(blockedHash),
                "guard output must name the blocked hash; output: " + output);
        assertTrue(
                !output.contains(BLOCKED_PLAINTEXT),
                "guard output must never echo the plaintext token; output: " + output);
    }

    static boolean isPythonAvailable() {
        try {
            Process p = new ProcessBuilder("python3", "--version").start();
            return p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (IOException | InterruptedException e) {
            return false;
        }
    }

    private static String sha256Hex(String value) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    }
}
