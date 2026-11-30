package com.eneik.factory.anonymisation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Popper-style falsification case: instead of asserting that a clean fixture stays clean,
 * we actively inject a blocked token and require the guard to catch it.
 *
 * <p>A suite that only ever runs on clean input has not attempted to falsify the guard.
 */
class InjectedTokenFalsificationTest {

    private static final String FIXED_SALT = "qa-fixed-salt-0001";

    /** Guard over a fixed set of blocked digests. */
    static final class Guard {
        private final List<String> blockedDigests;

        Guard(List<String> blockedDigests) {
            this.blockedDigests = List.copyOf(blockedDigests);
        }

        boolean isBlocked(String candidate) {
            String digest = SaltedDigestTest.saltedDigest(FIXED_SALT, candidate);
            return blockedDigests.contains(digest);
        }
    }

    @Test
    void injectedBlockedTokenIsDetected() {
        String blockedToken = "ENT-042";
        Guard guard = new Guard(List.of(SaltedDigestTest.saltedDigest(FIXED_SALT, blockedToken)));

        assertTrue(guard.isBlocked(blockedToken), "injected blocked token must be caught");
    }

    @Test
    void nonBlockedTokenIsNotFlagged() {
        Guard guard = new Guard(List.of(SaltedDigestTest.saltedDigest(FIXED_SALT, "ENT-042")));

        assertFalse(guard.isBlocked("ENT-043"), "a different entity must not be flagged");
    }

    @Test
    void guardDoesNotMatchOnDigestPrefixOrSubstring() {
        String blockedToken = "ENT-042";
        String blockedDigest = SaltedDigestTest.saltedDigest(FIXED_SALT, blockedToken);
        Guard guard = new Guard(List.of(blockedDigest));

        assertFalse(guard.isBlocked(blockedDigest.substring(0, 8)),
                "a digest prefix is not the blocked value");
        assertFalse(guard.isBlocked(blockedDigest),
                "the digest itself is not the plain value and must not be re-hashed into a match");
    }

    @Test
    void emptyBlockedSetNeverFlagsAnything() {
        Guard guard = new Guard(List.of());
        assertFalse(guard.isBlocked("ENT-001"));
        assertFalse(guard.isBlocked(""));
    }

    @Test
    void falsificationIsReproducibleAcrossRuns() {
        String blockedToken = "ENT-042";
        String first = SaltedDigestTest.saltedDigest(FIXED_SALT, blockedToken);
        String second = SaltedDigestTest.saltedDigest(FIXED_SALT, blockedToken);
        assertEquals(first, second, "the falsification fixture must be deterministic");
    }
}
