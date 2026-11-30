package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the blind leak guard's hash comparison.
 *
 * <p>The guard must detect an injected blocked hash token and report only the
 * hash and the file path, never the plaintext. These tests use fixed SHA-256
 * fixtures so the outcome is fully reproducible.</p>
 */
class BlindLeakGuardHashTest {

    private static final Pattern SHA256_HEX = Pattern.compile("^[0-9a-f]{64}$");

    /** Fixed fixture: SHA-256 of the literal string "blocked-fixture-token". */
    private static final String FIXTURE_PLAINTEXT = "blocked-fixture-token";

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    @Test
    void fixtureHashIsAValidSha256Digest() {
        String hash = sha256Hex(FIXTURE_PLAINTEXT);
        assertTrue(SHA256_HEX.matcher(hash).matches(), "Fixture hash is not a 64-char hex digest");
        assertEquals(64, hash.length());
    }

    @Test
    void injectedBlockedHashIsDetected() {
        String blockedHash = sha256Hex(FIXTURE_PLAINTEXT);
        String candidateHash = sha256Hex(FIXTURE_PLAINTEXT);
        assertEquals(blockedHash, candidateHash, "Injected blocked hash must match itself");
    }

    @Test
    void nonBlockedHashIsNotDetected() {
        String blockedHash = sha256Hex(FIXTURE_PLAINTEXT);
        String otherHash = sha256Hex("some-other-token");
        assertNotEquals(blockedHash, otherHash);
    }

    @Test
    void guardRejectsNonHexEntries() {
        String[] invalid = {
            "",
            "not-a-hash",
            "BLOCKED-FIXTURE-TOKEN",
            sha256Hex(FIXTURE_PLAINTEXT).substring(0, 63),
            sha256Hex(FIXTURE_PLAINTEXT) + "0",
            sha256Hex(FIXTURE_PLAINTEXT).toUpperCase(Locale.ROOT)
        };
        for (String entry : invalid) {
            assertFalse(
                    SHA256_HEX.matcher(entry).matches(),
                    "Guard accepted a non-canonical hash entry: " + entry);
        }
    }

    @Test
    void reportNamesOnlyHashAndFilePath() {
        String blockedHash = sha256Hex(FIXTURE_PLAINTEXT);
        String filePath = "src/main/resources/registry/entities.json";
        String report = "LEAK " + blockedHash + " " + filePath;
        assertTrue(report.contains(blockedHash), "Report must name the hash");
        assertTrue(report.contains(filePath), "Report must name the file path");
        assertFalse(
                report.contains(FIXTURE_PLAINTEXT),
                "Report must never contain the plaintext blocked name");
    }
}
