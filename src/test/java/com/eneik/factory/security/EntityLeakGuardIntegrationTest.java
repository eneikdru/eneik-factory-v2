package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration-level verification: a fixture repository with a seeded blocked
 * token must produce a blocked outcome, while a clean fixture repository must
 * produce an allowed outcome. The guard is executed as a real subprocess so the
 * outcome is the process exit code, not a mocked assertion.
 */
class EntityLeakGuardIntegrationTest {

    private static final String FIXED_SALT = "integration-salt-42";

    private static String sha256Hex(String salt, String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes(StandardCharsets.UTF_8));
            digest.update(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static Path guardScript() {
        Path candidate = Path.of("scripts", "entity_leak_guard.py");
        assertTrue(Files.exists(candidate), "entity_leak_guard.py must exist at " + candidate);
        return candidate;
    }

    private static int runGuard(Path blockedHashes, Path scanRoot) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(guardScript().toString());
        command.add("--blocked-hashes");
        command.add(blockedHashes.toString());
        command.add("--salt");
        command.add(FIXED_SALT);
        command.add("--scan");
        command.add(scanRoot.toString());
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        process.getInputStream().readAllBytes();
        return process.waitFor();
    }

    private static Path writeBlockedHashes(Path dir, String blockedValue) throws IOException {
        Path blocked = dir.resolve("blocked_hashes.json");
        Files.writeString(blocked,
                "[{\"hash\": \"" + sha256Hex(FIXED_SALT, blockedValue) + "\"}]\n",
                StandardCharsets.UTF_8);
        return blocked;
    }

    @Test
    void seededBlockedTokenProducesBlockedOutcome(@TempDir Path tempDir) throws Exception {
        Path blocked = writeBlockedHashes(tempDir, "ENT-013");
        Path repo = Files.createDirectories(tempDir.resolve("repo"));
        Files.writeString(repo.resolve("source.txt"), "harmless\nENT-013\nharmless\n",
                StandardCharsets.UTF_8);

        int exit = runGuard(blocked, repo);

        assertTrue(exit != 0, "a repository containing a seeded blocked token must be blocked");
    }

    @Test
    void cleanRepositoryProducesAllowedOutcome(@TempDir Path tempDir) throws Exception {
        Path blocked = writeBlockedHashes(tempDir, "ENT-013");
        Path repo = Files.createDirectories(tempDir.resolve("repo"));
        Files.writeString(repo.resolve("source.txt"), "harmless\nENT-014\nharmless\n",
                StandardCharsets.UTF_8);

        int exit = runGuard(blocked, repo);

        assertEquals(0, exit, "a clean repository must be allowed");
    }

    @Test
    void blockedOutcomeDoesNotPrintTheBlockedValue(@TempDir Path tempDir) throws Exception {
        Path blocked = writeBlockedHashes(tempDir, "ENT-013");
        Path repo = Files.createDirectories(tempDir.resolve("repo"));
        Files.writeString(repo.resolve("source.txt"), "ENT-013\n", StandardCharsets.UTF_8);

        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(guardScript().toString());
        command.add("--blocked-hashes");
        command.add(blocked.toString());
        command.add("--salt");
        command.add(FIXED_SALT);
        command.add("--scan");
        command.add(repo.toString());
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.waitFor();

        assertTrue(exit != 0, "seeded leak must block");
        assertFalse(output.contains("ENT-013"),
                "the blocked value must never be echoed in guard output");
    }
}
