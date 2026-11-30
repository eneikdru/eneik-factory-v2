package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Unit-level verification of the pure hashing and matching logic used by the
 * entity leak guard. These tests exercise the salted SHA-256 digest comparison,
 * malformed-line handling and exit-code mapping without touching the filesystem
 * or spawning a process, so they are deterministic and fast.
 *
 * <p>Falsification intent (Popper): the injected-token case actively tries to
 * defeat the guard by planting a token that is NOT in the blocked set and
 * asserting the guard does not report it, while a token that IS in the blocked
 * set must be reported. A guard that always returns "clean" would fail the
 * second assertion; a guard that always returns "blocked" would fail the first.
 */
class EntityLeakGuardUnitTest {

    private static final String SALT = "fixture-salt-0001";

    /** Mirrors the guard's salted digest: sha256(salt + ':' + token). */
    private static String saltedDigest(String salt, String token) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update((salt + ":" + token).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void saltedDigestIsStableAndSaltSensitive() {
        String a = saltedDigest(SALT, "ENT-042");
        String b = saltedDigest(SALT, "ENT-042");
        String c = saltedDigest("other-salt", "ENT-042");

        assertEquals(a, b, "same salt+token must produce the same digest");
        assertNotEquals(a, c, "different salt must produce a different digest");
        assertEquals(64, a.length(), "SHA-256 hex digest must be 64 chars");
    }

    @Test
    void digestComparisonMatchesOnlyExactSaltedToken() {
        String blocked = saltedDigest(SALT, "ENT-042");

        assertTrue(EntityLeakGuardLogic.digestMatches(blocked, SALT, "ENT-042"),
                "exact salted token must match");
        assertFalse(EntityLeakGuardLogic.digestMatches(blocked, SALT, "ENT-043"),
                "a different token must not match");
        assertFalse(EntityLeakGuardLogic.digestMatches(blocked, "wrong-salt", "ENT-042"),
                "same token under a different salt must not match");
    }

    @Test
    void malformedBlockedHashLinesAreSkippedNotFatal() {
        List<String> lines = List.of(
                "",
                "   ",
                "# comment line",
                "not-a-hex-digest",
                saltedDigest(SALT, "ENT-042"),
                "deadbeef");

        List<String> parsed = EntityLeakGuardLogic.parseBlockedHashes(lines);

        assertEquals(1, parsed.size(), "only the well-formed 64-char digest is kept");
        assertEquals(saltedDigest(SALT, "ENT-042"), parsed.get(0));
    }

    @Test
    void exitCodeMappingIsDeterministic() {
        assertEquals(0, EntityLeakGuardLogic.exitCodeFor(false, false),
                "clean run -> 0");
        assertEquals(1, EntityLeakGuardLogic.exitCodeFor(true, false),
                "leak detected -> 1");
        assertEquals(2, EntityLeakGuardLogic.exitCodeFor(false, true),
                "configuration/IO error -> 2");
        assertEquals(2, EntityLeakGuardLogic.exitCodeFor(true, true),
                "error dominates leak -> 2");
    }

    @Test
    void injectedTokenFalsificationCase() {
        // The blocked set contains ENT-042 only. We inject ENT-777 (not blocked)
        // and assert the guard does not flag it, then inject ENT-042 and assert
        // it does. This is the falsification case required by the AC.
        String blockedDigest = saltedDigest(SALT, "ENT-042");

        boolean injectedClean = EntityLeakGuardLogic.digestMatches(blockedDigest, SALT, "ENT-777");
        boolean injectedBlocked = EntityLeakGuardLogic.digestMatches(blockedDigest, SALT, "ENT-042");

        assertFalse(injectedClean, "injected non-blocked token must not be flagged");
        assertTrue(injectedBlocked, "injected blocked token must be flagged");
    }
}
