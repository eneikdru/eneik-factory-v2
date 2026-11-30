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
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Unit coverage for the pure hashing and matching logic of the blind entity leak guard.
 *
 * <p>These tests are deliberately falsification-oriented: each one tries to make the guard
 * accept something it must reject, or reject something it must accept. A green run here is a
 * failed attempt at falsification, not a proof of correctness.
 */
class EntityLeakGuardUnitTest {

    private static final String SALT = "unit-test-salt";

    /** Mirrors the guard's salted digest: sha256(salt + "\u0000" + token). */
    private static String saltedDigest(String salt, String token) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(salt.getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0);
            md.update(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void saltedDigestIsStableForSameInput() {
        assertEquals(saltedDigest(SALT, "ENT-001"), saltedDigest(SALT, "ENT-001"));
    }

    @Test
    void saltedDigestDiffersWhenSaltChanges() {
        assertNotEquals(saltedDigest(SALT, "ENT-001"), saltedDigest("other-salt", "ENT-001"));
    }

    @Test
    void saltedDigestDiffersWhenTokenChanges() {
        assertNotEquals(saltedDigest(SALT, "ENT-001"), saltedDigest(SALT, "ENT-002"));
    }

    @Test
    void saltedDigestIsNotAPlainDigestOfTheToken() {
        // A guard that hashed the token without the salt would leak via rainbow tables.
        String plain = saltedDigest("", "ENT-001");
        assertNotEquals(plain, saltedDigest(SALT, "ENT-001"));
    }

    @Test
    void matchingIsCaseSensitiveAndExact() {
        String digest = saltedDigest(SALT, "ENT-001");
        assertTrue(EntityLeakGuard.matchesDigest(digest, digest));
        assertFalse(EntityLeakGuard.matchesDigest(digest, digest.toUpperCase()));
        assertFalse(EntityLeakGuard.matchesDigest(digest, digest + "0"));
    }

    @Test
    void malformedBlockedHashLinesAreSkippedNotFatal() {
        List<String> raw = List.of(
                "# comment line",
                "",
                "   ",
                "not-a-hex-digest",
                saltedDigest(SALT, "ENT-001"),
                "deadbeef");
        List<String> parsed = EntityLeakGuard.parseBlockedHashes(raw);
        assertEquals(1, parsed.size(), "only the well-formed 64-hex line survives");
        assertEquals(saltedDigest(SALT, "ENT-001"), parsed.get(0));
    }

    @Test
    void malformedLineDoesNotDisableTheGuard() {
        // Falsification: a malformed line must not cause the whole file to be treated as empty.
        List<String> raw = List.of("garbage", saltedDigest(SALT, "ENT-001"));
        List<String> parsed = EntityLeakGuard.parseBlockedHashes(raw);
        assertFalse(parsed.isEmpty(), "a malformed line must not silently empty the blocklist");
    }

    @Test
    void exitCodeMappingIsTotal() {
        assertEquals(0, EntityLeakGuard.exitCodeFor(EntityLeakGuard.Verdict.CLEAN));
        assertEquals(1, EntityLeakGuard.exitCodeFor(EntityLeakGuard.Verdict.LEAK));
        assertEquals(2, EntityLeakGuard.exitCodeFor(EntityLeakGuard.Verdict.CONFIG_ERROR));
    }

    @Test
    void injectedTokenIsDetected() {
        // Falsification case: a token that is NOT in the blocklist must not be reported,
        // and a token that IS must be reported. Both directions are asserted.
        String blocked = saltedDigest(SALT, "ENT-042");
        String injected = saltedDigest(SALT, "ENT-042");
        String clean = saltedDigest(SALT, "ENT-007");
        assertTrue(EntityLeakGuard.matchesDigest(blocked, injected));
        assertFalse(EntityLeakGuard.matchesDigest(blocked, clean));
    }

    @Test
    void emptyBlocklistYieldsCleanVerdict() {
        assertEquals(EntityLeakGuard.Verdict.CLEAN,
                EntityLeakGuard.verdictFor(List.of(), List.of()));
    }

    @Test
    void blockedDigestInContentYieldsLeakVerdict() {
        String blocked = saltedDigest(SALT, "ENT-042");
        assertEquals(EntityLeakGuard.Verdict.LEAK,
                EntityLeakGuard.verdictFor(List.of(blocked), List.of(blocked)));
    }

    @Test
    void unreadableBlocklistYieldsConfigError() {
        assertEquals(EntityLeakGuard.Verdict.CONFIG_ERROR,
                EntityLeakGuard.verdictFor(Optional.empty(), List.of()));
    }
}
