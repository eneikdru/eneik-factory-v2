package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
 * Integration layer of the QA pyramid: registry + audit gate.
 *
 * <p>A fixture branch with a seeded blocked token must produce a blocked outcome; a clean
 * branch must produce an allowed one. The gate is exercised through the same entry point
 * the CI workflow uses, so the assertion is about the real gate outcome and not about a
 * mocked stand-in.
 */
class EntityLeakGuardIntegrationTest {

    private static final String FIXED_SALT = "qa-fixed-salt-0001";

    @TempDir
    Path tempDir;

    private static String saltedDigest(String salt, String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest((salt + value).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private Path writeBlockedHashes(String... values) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (String value : values) {
            sb.append(saltedDigest(FIXED_SALT, value)).append('\n');
        }
        Path file = tempDir.resolve("blocked_hashes.json");
        Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
        return file;
    }

    private Path writeFixtureBranch(String branchName, String fileContent) throws IOException {
        Path branch = tempDir.resolve(branchName);
        Files.createDirectories(branch);
        Files.writeString(branch.resolve("fixture.txt"), fileContent, StandardCharsets.UTF_8);
        return branch;
    }

    private int runGate(Path blockedHashes, Path branch) throws IOException, InterruptedException {
        Path script = Path.of("scripts", "entity_leak_guard.py").toAbsolutePath();
        assertTrue(Files.exists(script), "entity_leak_guard.py must exist at " + script);

        ProcessBuilder pb = new ProcessBuilder(
                "python3", script.toString(),
                "--blocked-hashes", blockedHashes.toString(),
                "--salt", FIXED_SALT,
                "--scan", branch.toString());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        process.getInputStream().readAllBytes();
        return process.waitFor();
    }

    @Test
    void seededBlockedTokenProducesBlockedOutcome() throws Exception {
        Path blocked = writeBlockedHashes("ENT-SEEDED-BLOCKED");
        Path branch = writeFixtureBranch("branch-with-leak", "ok\nENT-SEEDED-BLOCKED\n");

        int exitCode = runGate(blocked, branch);

        assertEquals(1, exitCode, "a seeded blocked token must block the branch");
    }

    @Test
    void cleanBranchProducesAllowedOutcome() throws Exception {
        Path blocked = writeBlockedHashes("ENT-SEEDED-BLOCKED");
        Path branch = writeFixtureBranch("clean-branch", "ENT-001 SLOT-00\n");

        int exitCode = runGate(blocked, branch);

        assertEquals(0, exitCode, "a clean branch must be allowed");
    }

    @Test
    void blockedOutcomeDoesNotDiscloseTheBlockedValue() throws Exception {
        Path blocked = writeBlockedHashes("ENT-SEEDED-BLOCKED");
        Path branch = writeFixtureBranch("branch-with-leak", "ENT-SEEDED-BLOCKED\n");

        Path script = Path.of("scripts", "entity_leak_guard.py").toAbsolutePath();
        ProcessBuilder pb = new ProcessBuilder(
                "python3", script.toString(),
                "--blocked-hashes", blocked.toString(),
                "--salt", FIXED_SALT,
                "--scan", branch.toString());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        process.waitFor();

        assertFalse(output.contains("ENT-SEEDED-BLOCKED"),
                "the gate must report the location, never the blocked value");
    }
}
