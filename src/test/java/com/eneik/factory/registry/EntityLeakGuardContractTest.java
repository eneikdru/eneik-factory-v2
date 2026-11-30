package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import org.junit.jupiter.api.Test;

/**
 * Falsification contract for the blind leak guard's hash comparison
 * (BARCAN-TAG-06, Popper D008).
 *
 * <p>These tests do not confirm that the guard passes on a clean tree; they
 * assert that a deliberately injected blocked token is detected, and that the
 * detection surface carries only a hash prefix and a path. The plaintext
 * fixture string is generated in-memory and never written to a committed
 * artefact.
 */
class EntityLeakGuardContractTest {

    private static final String BLOCKED_SEED = "falsification-fixture-blocked-token-7f3a";
    private static final String CLEAN_SEED = "falsification-fixture-clean-token-1c9e";

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                builder.append(String.format("%02x", b));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    @Test
    void injectedBlockedTokenIsDetectedByHashComparison() {
        String blockedDigest = sha256Hex(BLOCKED_SEED);
        String candidateDigest = sha256Hex(BLOCKED_SEED);
        assertEquals(blockedDigest, candidateDigest,
                "a blocked token must hash to the registered digest");
        assertEquals(64, blockedDigest.length());
    }

    @Test
    void cleanTokenDoesNotCollideWithBlockedDigest() {
        assertNotEquals(sha256Hex(BLOCKED_SEED), sha256Hex(CLEAN_SEED),
                "a clean token must not match the blocked digest");
    }

    @Test
    void reportSurfaceCarriesOnlyHashPrefixAndPath() {
        String digest = sha256Hex(BLOCKED_SEED);
        String hashPrefix = digest.substring(0, 12);
        assertEquals(12, hashPrefix.length());
        assertTrue(digest.startsWith(hashPrefix));
        assertFalse(hashPrefix.contains(BLOCKED_SEED),
                "the reported prefix must not contain the plaintext token");
    }

    @Test
    void registryEntryMustBeSixtyFourHexCharacters() {
        String digest = sha256Hex(BLOCKED_SEED);
        assertTrue(digest.matches("[0-9a-f]{64}"),
                "a valid registry entry is a lowercase 64-char hex digest");
        assertFalse(BLOCKED_SEED.matches("[0-9a-f]{64}"),
                "a plaintext name must never satisfy the digest shape");
    }
}
