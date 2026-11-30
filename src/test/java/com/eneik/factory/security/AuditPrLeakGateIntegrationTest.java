package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
 * Integration test that drives the real {@code scripts/audit_pr.py} entry point
 * against a seeded leaking tree and asserts the PR step is refused.
 *
 * <p>The seeded tree lives in a JUnit temporary directory and is deleted with the
 * test, so no plaintext blocked name is ever committed to the repository.
 */
class AuditPrLeakGateIntegrationTest {

    private static final String AUDIT_SCRIPT = "scripts/audit_pr.py";

    @TempDir
    Path tempDir;

    @Test
    void auditPrRefusesSeededLeakingTreeWithNonZeroExit() throws Exception {
        Path leakingTree = Files.createDirectories(tempDir.resolve("repo"));
        String blockedToken = "seeded-blocked-" + sha256Hex("audit-pr-fixture");
        Files.writeString(
                leakingTree.resolve("leaking.txt"),
                "line with " + blockedToken + " inside\n",
                StandardCharsets.UTF_8);

        Path blockedHashes = leakingTree.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\n  \"blocked_hashes\": [\n    \"" + sha256Hex(blockedToken) + "\"\n  ]\n}\n",
                StandardCharsets.UTF_8);

        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                AUDIT_SCRIPT,
                "--root",
                leakingTree.toAbsolutePath().toString(),
                "--blocked-hashes",
                blockedHashes.toAbsolutePath().toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();

        assertNotEquals(0, exitCode, "audit_pr must refuse a leaking tree: " + output);
        assertTrue(
                output.contains("leaking.txt"),
                "refusal must name the offending file: " + output);
        assertTrue(
                output.contains(sha256Hex(blockedToken)),
                "refusal must name the blocked hash: " + output);
    }

    @Test
    void auditPrAcceptsCleanTreeWithZeroExit() throws Exception {
        Path cleanTree = Files.createDirectories(tempDir.resolve("clean-repo"));
        Files.writeString(
                cleanTree.resolve("README.md"),
                "# Clean\n\nNothing blocked here.\n",
                StandardCharsets.UTF_8);

        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                AUDIT_SCRIPT,
                "--root",
                cleanTree.toAbsolutePath().toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();

        assertEquals(0, exitCode, "audit_pr must accept a clean tree: " + output);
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
