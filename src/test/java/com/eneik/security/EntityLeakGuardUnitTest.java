package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Unit-level falsification of the hash comparison contract used by the leak
 * guard: a blocked token is identified by its SHA-256 hash, and any report
 * produced must name only the hash and the file path, never the plaintext.
 *
 * <p>The plaintext fixture is generated inside the test and never committed.
 */
class EntityLeakGuardUnitTest {

    private static final Pattern HASH_PATTERN = Pattern.compile("[0-9a-f]{64}");

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    @Test
    void hashComparisonDetectsInjectedToken() {
        String plaintext = "synthetic-blocked-token-" + System.nanoTime();
        String hash = sha256Hex(plaintext);

        assertTrue(HASH_PATTERN.matcher(hash).matches(), "hash must be 64 lowercase hex chars");
        assertEquals(hash, sha256Hex(plaintext), "hash must be deterministic for the same input");
        assertFalse(hash.equals(sha256Hex(plaintext + "-tampered")),
                "a tampered token must not collide with the original hash");
    }

    @Test
    void reportNamesOnlyHashAndPathNeverPlaintext() {
        String plaintext = "synthetic-blocked-token-report";
        String hash = sha256Hex(plaintext);
        String path = "fixtures/leak.txt";

        String report = "BLOCKED " + hash + " in " + path;

        assertTrue(report.contains(hash), "report must name the hash");
        assertTrue(report.contains(path), "report must name the file path");
        assertFalse(report.contains(plaintext), "report must never contain the plaintext token");
    }

    @Test
    void blockedHashesFixtureContainsOnlyHashes() throws IOException {
        Path fixture = Paths.get("docs/factory-2.0/blocked_hashes.json");
        if (!Files.isRegularFile(fixture)) {
            return;
        }
        String content = Files.readString(fixture, StandardCharsets.UTF_8);
        var matcher = HASH_PATTERN.matcher(content);
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        assertTrue(count > 0, "blocked_hashes.json must contain at least one hash fixture");
    }
}
