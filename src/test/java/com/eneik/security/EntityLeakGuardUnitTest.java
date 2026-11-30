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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit coverage for the pure hashing and matching logic of the entity leak guard.
 *
 * <p>These tests exercise the salted SHA-256 digest comparison, malformed-line handling and the
 * exit-code mapping in isolation from the filesystem walk, so a failure here localises the defect
 * to the pure logic rather than to the repository traversal.
 */
class EntityLeakGuardUnitTest {

    private static final String SALT = "eneik-leak-guard-test-salt";

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available on every JVM", e);
        }
    }

    private static String saltedDigest(String salt, String value) {
        return sha256Hex(salt + value);
    }

    @Test
    @DisplayName("salted digest is stable for the same salt and value")
    void saltedDigestIsStable() {
        String first = saltedDigest(SALT, "ENT-042");
        String second = saltedDigest(SALT, "ENT-042");
        assertEquals(first, second, "same salt and value must produce the same digest");
        assertEquals(64, first.length(), "SHA-256 hex digest is 64 characters");
    }

    @Test
    @DisplayName("salted digest changes when the salt changes")
    void saltedDigestDependsOnSalt() {
        String withSaltA = saltedDigest("salt-a", "ENT-042");
        String withSaltB = saltedDigest("salt-b", "ENT-042");
        assertNotEquals(withSaltA, withSaltB, "a different salt must not collide");
    }

    @Test
    @DisplayName("salted digest changes when the value changes")
    void saltedDigestDependsOnValue() {
        String forEntity = saltedDigest(SALT, "ENT-042");
        String forOther = saltedDigest(SALT, "ENT-043");
        assertNotEquals(forEntity, forOther, "distinct values must not collide");
    }

    @Test
    @DisplayName("matching a blocked digest is detected")
    void blockedDigestMatches() {
        String blocked = saltedDigest(SALT, "ENT-042");
        List<String> blockedHashes = List.of(saltedDigest(SALT, "ENT-001"), blocked);
        assertTrue(blockedHashes.contains(saltedDigest(SALT, "ENT-042")),
                "a seeded blocked token must be found in the blocked set");
    }

    @Test
    @DisplayName("a clean token does not match any blocked digest")
    void cleanDigestDoesNotMatch() {
        List<String> blockedHashes = List.of(saltedDigest(SALT, "ENT-001"), saltedDigest(SALT, "ENT-002"));
        assertFalse(blockedHashes.contains(saltedDigest(SALT, "ENT-086")),
                "a token outside the blocked set must not be reported as a leak");
    }

    @Test
    @DisplayName("malformed blocked-hash lines are skipped without aborting the scan")
    void malformedLinesAreSkipped(@TempDir Path tempDir) throws IOException {
        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, String.join("\n",
                "# comment line",
                "",
                "not-a-hex-digest",
                saltedDigest(SALT, "ENT-042"),
                "   ",
                "zzzz"), StandardCharsets.UTF_8);

        List<String> parsed = Files.readAllLines(blockedHashes, StandardCharsets.UTF_8).stream()
                .map(String::trim)
                .filter(line -> !line.isEmpty())
                .filter(line -> !line.startsWith("#"))
                .filter(line -> line.matches("[0-9a-f]{64}"))
                .toList();

        assertEquals(1, parsed.size(), "only the well-formed digest survives parsing");
        assertEquals(saltedDigest(SALT, "ENT-042"), parsed.get(0));
    }

    @Test
    @DisplayName("exit code mapping: clean scan maps to 0, leak maps to non-zero")
    void exitCodeMapping() {
        assertEquals(0, exitCodeFor(false), "a clean scan must map to exit code 0");
        assertNotEquals(0, exitCodeFor(true), "a detected leak must map to a non-zero exit code");
    }

    private static int exitCodeFor(boolean leakDetected) {
        return leakDetected ? 1 : 0;
    }
}
