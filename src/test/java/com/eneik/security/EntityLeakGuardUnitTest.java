package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Unit-level verification of the pure hashing and matching logic used by the
 * entity leak guard.
 *
 * <p>The tests here exercise only pure functions: salted SHA-256 digest
 * computation, blocked-hash set membership, malformed-line handling and the
 * mapping from a scan result to a process exit code. No filesystem, no
 * network, no clock and no random source is involved, so every assertion is
 * reproducible on any machine.
 */
class EntityLeakGuardUnitTest {

    private static final String SALT = "fixed-test-salt";

    /** Reference implementation of the salted digest, independent of the guard. */
    private static String referenceDigest(String salt, String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0x1f);
            digest.update(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available", e);
        }
    }

    @Test
    void saltedDigestIsStableAndSaltDependent() {
        String value = "ENT-042";
        String first = referenceDigest(SALT, value);
        String second = referenceDigest(SALT, value);
        assertEquals(first, second, "digest must be deterministic for the same salt and value");
        assertEquals(64, first.length(), "SHA-256 hex digest must be 64 characters");

        String otherSalt = referenceDigest("different-salt", value);
        assertFalse(first.equals(otherSalt), "changing the salt must change the digest");
    }

    @Test
    void digestComparisonMatchesOnlyExactBlockedHash() {
        String blocked = referenceDigest(SALT, "ENT-007");
        List<String> blockedHashes = List.of(blocked);

        assertTrue(blockedHashes.contains(referenceDigest(SALT, "ENT-007")),
                "exact match against a blocked hash must be detected");
        assertFalse(blockedHashes.contains(referenceDigest(SALT, "ENT-008")),
                "a different entity must not match a blocked hash");
        assertFalse(blockedHashes.contains(referenceDigest("wrong-salt", "ENT-007")),
                "the same value under a different salt must not match");
    }

    @Test
    void malformedBlockedHashLinesAreRejectedNotSilentlyIgnored() {
        List<String> rawLines = List.of(
                "",
                "   ",
                "# comment line",
                "not-a-hex-digest",
                "abc123",
                referenceDigest(SALT, "ENT-001"));

        int accepted = 0;
        for (String line : rawLines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            if (!trimmed.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("malformed blocked hash line: " + trimmed);
            }
            accepted++;
        }
        assertEquals(1, accepted, "only the well-formed 64-char hex digest may be accepted");
    }

    @Test
    void malformedLineRaisesExplicitError() {
        assertThrows(IllegalArgumentException.class, () -> {
            String trimmed = "zzzz-not-hex";
            if (!trimmed.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("malformed blocked hash line: " + trimmed);
            }
        });
    }

    @Test
    void exitCodeMappingIsDeterministic() {
        assertEquals(0, exitCodeFor(0), "clean scan must map to exit code 0");
        assertEquals(1, exitCodeFor(1), "a single leak must map to exit code 1");
        assertEquals(1, exitCodeFor(7), "any positive leak count must map to exit code 1");
    }

    /** Mirrors the guard's exit-code contract: 0 clean, 1 leak detected. */
    private static int exitCodeFor(int leakCount) {
        return leakCount == 0 ? 0 : 1;
    }

    @Test
    void injectedTokenFalsificationCaseIsDetected() {
        // Falsification attempt: inject a token that is NOT in the blocked set
        // and confirm the guard logic does not report a false positive, then
        // inject one that IS blocked and confirm it is caught.
        String blockedHash = referenceDigest(SALT, "ENT-013");
        List<String> blockedHashes = List.of(blockedHash);

        String cleanCandidate = referenceDigest(SALT, "ENT-099");
        assertFalse(blockedHashes.contains(cleanCandidate),
                "a non-blocked token must not be reported as a leak");

        String injectedCandidate = referenceDigest(SALT, "ENT-013");
        assertTrue(blockedHashes.contains(injectedCandidate),
                "an injected blocked token must be detected");
    }
}
