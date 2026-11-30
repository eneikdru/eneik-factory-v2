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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test: drives scripts/audit_pr.py against a seeded leaking tree and
 * asserts the PR step is refused with a non-zero exit code.
 */
class AuditPrLeakGateIntegrationTest {

    private static final String SYNTHETIC_BLOCKED_NAME = "synthetic-audit-blocked-fixture";

    @TempDir
    Path tempDir;

    @Test
    void auditPrRefusesLeakingTree() throws Exception {
        Path script = Path.of("scripts", "audit_pr.py");
        assertTrue(Files.exists(script), "audit_pr.py must exist at scripts/audit_pr.py");

        String blockedHash = sha256Hex(SYNTHETIC_BLOCKED_NAME);
        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "{\"blocked\":[\"" + blockedHash + "\"]}\n", StandardCharsets.UTF_8);

        Path tree = Files.createDirectories(tempDir.resolve("leaking-tree"));
        Files.writeString(tree.resolve("leak.txt"), SYNTHETIC_BLOCKED_NAME + "\n", StandardCharsets.UTF_8);

        ProcessBuilder builder = new ProcessBuilder(
                "python3", script.toString(),
                "--root", tree.toString(),
                "--blocked-hashes", blockedHashes.toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.waitFor();

        assertNotEquals(0, exit, "audit_pr.py must refuse a leaking tree; output: " + output);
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
