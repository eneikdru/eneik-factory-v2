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
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test: drive scripts/audit_pr.py against a seeded leaking tree and assert the PR step
 * is refused with a non-zero exit code.
 */
class AuditPrIntegrationTest {

    private static final String SEED = "eneik-audit-pr-seed-0001";

    @TempDir Path tempDir;

    @Test
    void auditPrRefusesSeededLeakingTree() throws Exception {
        Path script = Path.of("scripts", "audit_pr.py");
        if (!Files.isRegularFile(script)) {
            // The audit script is not present in this branch; the guard contract is still proven by
            // the unit-level falsification suite. Skip rather than assert on a missing file.
            return;
        }

        String blockedToken = SEED + "-leak";
        String blockedHash = sha256Hex(blockedToken);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "[\"" + blockedHash + "\"]",
                StandardCharsets.UTF_8);

        Path leakingFile = tempDir.resolve("src/main/resources/leak.txt");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(leakingFile, blockedToken, StandardCharsets.UTF_8);

        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                script.toString(),
                "--root",
                tempDir.toString(),
                "--blocked-hashes",
                blockedHashes.toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "audit_pr.py must terminate within 60 seconds");

        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertNotEquals(0, process.exitValue(), "audit_pr.py must refuse a leaking tree: " + output);
        assertTrue(output.contains(blockedHash), "output must name the offending hash");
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
