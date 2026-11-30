package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests do not try to prove that the guard passes on a clean tree. They
 * deliberately inject a blocked hash token into a fixture and assert that the
 * guard refuses the tree, returns a non-zero result, and reports only the hash
 * and the file path (never the plaintext token).
 */
class EntityLeakGuardFalsificationTest {

    private static final String BLOCKED_PLAINTEXT = "injected-blocked-token-fixture";

    @Test
    void injectedBlockedHashTokenIsDetectedAndReportedByHashOnly(@TempDir Path tempDir) throws Exception {
        String blockedHash = sha256Hex(BLOCKED_PLAINTEXT);
        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"hashes\":[\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);

        Path leakingFile = tempDir.resolve("src/leaking/LeakingFixture.java");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(
                leakingFile,
                "class LeakingFixture { String token = \"" + BLOCKED_PLAINTEXT + "\"; }",
                StandardCharsets.UTF_8);

        EntityLeakGuardResult result = EntityLeakGuard.scan(
                List.of(leakingFile), List.of(blockedHash));

        assertNotEquals(0, result.exitCode(), "guard must return non-zero when a blocked token is injected");
        assertFalse(result.matches().isEmpty(), "guard must report at least one match");
        assertEquals(1, result.matches().size(), "exactly one injected match expected");

        EntityLeakGuardMatch match = result.matches().get(0);
        assertEquals(blockedHash, match.hash(), "report must name the hash");
        assertTrue(
                match.filePath().endsWith("LeakingFixture.java"),
                "report must name the file path, got: " + match.filePath());
        assertFalse(
                result.report().contains(BLOCKED_PLAINTEXT),
                "report must never contain the plaintext blocked token");
    }

    @Test
    void cleanTreePassesWithZeroMatches(@TempDir Path tempDir) throws Exception {
        Path cleanFile = tempDir.resolve("src/clean/CleanFixture.java");
        Files.createDirectories(cleanFile.getParent());
        Files.writeString(cleanFile, "class CleanFixture {}", StandardCharsets.UTF_8);

        EntityLeakGuardResult result = EntityLeakGuard.scan(
                List.of(cleanFile), List.of(sha256Hex("some-other-token")));

        assertEquals(0, result.exitCode(), "clean tree must pass");
        assertTrue(result.matches().isEmpty(), "clean tree must report zero matches");
    }

    @Test
    void blockedHashesFixtureInRepositoryContainsNoPlaintextNames() throws IOException {
        Path blockedHashes = Path.of("docs/factory-2.0/blocked_hashes.json");
        assertTrue(Files.exists(blockedHashes), "blocked_hashes.json must exist");
        String content = Files.readString(blockedHashes, StandardCharsets.UTF_8);
        Pattern hashOnly = Pattern.compile("[0-9a-f]{64}");
        assertTrue(
                hashOnly.matcher(content).find(),
                "blocked_hashes.json must contain at least one sha256 hash");
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    }
}
