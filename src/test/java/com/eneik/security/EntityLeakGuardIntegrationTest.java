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
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration coverage for the registry and audit wiring of the leak guard.
 *
 * <p>A fixture branch is materialised on disk: one variant seeds a blocked token, the other stays
 * clean. The guard is executed as a real subprocess against each fixture so the outcome is the
 * guard's own exit code, not a re-implementation of its logic inside the test.
 */
class EntityLeakGuardIntegrationTest {

    private static final String SALT = "eneik-leak-guard-test-salt";
    private static final String BLOCKED_TOKEN = "ENT-042";

    private static Path guardScript() {
        Path script = Path.of("scripts", "entity_leak_guard.py");
        assertTrue(Files.isRegularFile(script), "scripts/entity_leak_guard.py must exist in the repository");
        return script;
    }

    private static String saltedDigest(String salt, String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest((salt + value).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available on every JVM", e);
        }
    }

    private static int runGuard(Path repositoryRoot, Path blockedHashes) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(
                "python3", guardScript().toString(),
                "--root", repositoryRoot.toString(),
                "--blocked-hashes", blockedHashes.toString(),
                "--salt", SALT);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 120s");
        }
        return process.exitValue();
    }

    @Test
    @DisplayName("a fixture branch with a seeded blocked token produces a blocked outcome")
    void seededBlockedTokenIsBlocked(@TempDir Path tempDir) throws IOException, InterruptedException {
        Path repositoryRoot = tempDir.resolve("repo");
        Files.createDirectories(repositoryRoot.resolve("src"));
        Files.writeString(repositoryRoot.resolve("src").resolve("Leaky.java"),
                "class Leaky { String name = \"" + BLOCKED_TOKEN + "\"; }\n", StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, saltedDigest(SALT, BLOCKED_TOKEN) + "\n", StandardCharsets.UTF_8);

        int exitCode = runGuard(repositoryRoot, blockedHashes);
        assertTrue(exitCode != 0, "a seeded blocked token must produce a non-zero (blocked) exit code");
    }

    @Test
    @DisplayName("a clean fixture branch produces an allowed outcome")
    void cleanBranchIsAllowed(@TempDir Path tempDir) throws IOException, InterruptedException {
        Path repositoryRoot = tempDir.resolve("repo");
        Files.createDirectories(repositoryRoot.resolve("src"));
        Files.writeString(repositoryRoot.resolve("src").resolve("Clean.java"),
                "class Clean { String name = \"ENT-086\"; }\n", StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, saltedDigest(SALT, BLOCKED_TOKEN) + "\n", StandardCharsets.UTF_8);

        int exitCode = runGuard(repositoryRoot, blockedHashes);
        assertEquals(0, exitCode, "a clean branch must produce exit code 0 (allowed)");
    }

    @Test
    @DisplayName("the shipped blocked-hash registry parses and is non-empty")
    void shippedBlockedHashesParse() throws IOException {
        Path shipped = Path.of("docs", "factory-2.0", "blocked_hashes.json");
        assertTrue(Files.isRegularFile(shipped), "docs/factory-2.0/blocked_hashes.json must exist");
        List<String> lines = Files.readAllLines(shipped, StandardCharsets.UTF_8);
        assertFalse(lines.isEmpty(), "the shipped blocked-hash registry must not be empty");
    }
}
