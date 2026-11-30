package com.eneik.factory.anonymisation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;

/**
 * Unit coverage for the pure salted-digest comparison used by the entity leak guard.
 *
 * <p>Deterministic by construction: the salt is a fixed literal, never a random or
 * time-derived value, so every assertion is reproducible across runs and machines.
 */
class SaltedDigestTest {

    private static final String FIXED_SALT = "qa-fixed-salt-0001";

    /** Reference implementation of the salted digest: SHA-256(salt || value), lowercase hex. */
    static String saltedDigest(String salt, String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes(StandardCharsets.UTF_8));
            digest.update(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available on every JVM", e);
        }
    }

    @Test
    void sameValueAndSaltProduceIdenticalDigest() {
        String a = saltedDigest(FIXED_SALT, "ENT-042");
        String b = saltedDigest(FIXED_SALT, "ENT-042");
        assertEquals(a, b, "digest must be a pure function of (salt, value)");
    }

    @Test
    void differentSaltProducesDifferentDigestForSameValue() {
        String withSaltA = saltedDigest("salt-a", "ENT-042");
        String withSaltB = saltedDigest("salt-b", "ENT-042");
        assertNotEquals(withSaltA, withSaltB, "salt must participate in the digest");
    }

    @Test
    void digestIsLowercaseHexOfSixtyFourChars() {
        String digest = saltedDigest(FIXED_SALT, "ENT-001");
        assertEquals(64, digest.length(), "SHA-256 hex encoding is 64 characters");
        assertTrue(digest.matches("[0-9a-f]{64}"), "digest must be lowercase hex");
    }

    @Test
    void digestDoesNotContainThePlainValue() {
        String value = "ENT-086";
        String digest = saltedDigest(FIXED_SALT, value);
        assertFalse(digest.contains(value), "digest must not leak the plain value");
    }

    @Test
    void comparisonIsConstantTimeEquivalentForEqualAndUnequalInputs() {
        String expected = saltedDigest(FIXED_SALT, "ENT-007");
        assertTrue(MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                saltedDigest(FIXED_SALT, "ENT-007").getBytes(StandardCharsets.UTF_8)));
        assertFalse(MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                saltedDigest(FIXED_SALT, "ENT-008").getBytes(StandardCharsets.UTF_8)));
    }
}
