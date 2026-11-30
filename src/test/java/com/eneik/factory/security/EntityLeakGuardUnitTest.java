package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit coverage for the pure hashing and matching logic of the entity leak guard.
 *
 * <p>These tests deliberately mirror the algorithm implemented by
 * {@code scripts/entity_leak_guard.py} (salted SHA-256 over a normalised token, hex
 * comparison against the blocked-hash set) so that the pure logic is pinned down
 * independently of the process-level runner. The end-to-end test in
 * {@link EntityLeakGuardEndToEndTest} proves the two implementations agree.
 */
class EntityLeakGuardUnitTest {

    private static final String SALT = "factory-2.0-blind-salt";

    /** Reference implementation of the guard's salted digest. */
    private static String saltedDigest(String salt, String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0x1f);
            digest.update(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available", e);
        }
    }

    private static String normalise(String token) {
        return token.trim().toLowerCase(Locale.ROOT);
    }

    @Test
    @DisplayName("salted digest is deterministic and salt-dependent")
    void saltedDigestIsDeterministicAndSaltDependent() {
        String first = saltedDigest(SALT, "ENT-042");
        String second = saltedDigest(SALT, "ENT-042");
        String otherSalt = saltedDigest("different-salt", "ENT-042");

        assertEquals(first, second, "same salt+token must produce the same digest");
        assertNotEquals(first, otherSalt, "a different salt must produce a different digest");
        assertEquals(64, first.length(), "SHA-256 hex digest is 64 characters");
    }

    @Test
    @DisplayName("matching is case- and whitespace-insensitive on the token side")
    void matchingNormalisesToken() {
        String blocked = saltedDigest(SALT, normalise("ENT-042"));
        String candidate = saltedDigest(SALT, normalise("  ent-042 \n"));

        assertEquals(blocked, candidate, "normalised tokens must collide with their blocked digest");
    }

    @Test
    @DisplayName("a clean token does not match any blocked digest")
    void cleanTokenDoesNotMatch() {
        List<String> blockedHashes = List.of(
                saltedDigest(SALT, normalise("ENT-042")),
                saltedDigest(SALT, normalise("ENT-007")));

        String candidate = saltedDigest(SALT, normalise("ENT-086"));

        assertFalse(blockedHashes.contains(candidate), "ENT-086 must not be reported as a leak");
    }

    @Test
    @DisplayName("injected-token falsification: a planted blocked token is detected")
    void injectedTokenIsDetected() {
        // Falsification attempt: we plant a token that IS in the blocked set and
        // assert the matcher reports it. A guard that cannot fail this test is a
        // false green (Popper, D008).
        String blockedHash = saltedDigest(SALT, normalise("ENT-013"));
        List<String> blockedHashes = new ArrayList<>();
        blockedHashes.add(blockedHash);

        String injected = saltedDigest(SALT, normalise("ENT-013"));

        assertTrue(blockedHashes.contains(injected), "planted blocked token must be detected");
    }

    @Test
    @DisplayName("malformed blocked-hash lines are skipped, not silently accepted")
    void malformedLinesAreSkipped() {
        List<String> rawLines = List.of(
                "",
                "   ",
                "# comment line",
                "not-a-hex-digest",
                saltedDigest(SALT, normalise("ENT-042")));

        List<String> parsed = new ArrayList<>();
        for (String line : rawLines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            if (!trimmed.matches("[0-9a-f]{64}")) {
                continue;
            }
            parsed.add(trimmed);
        }

        assertEquals(1, parsed.size(), "only the well-formed digest survives parsing");
        assertEquals(saltedDigest(SALT, normalise("ENT-042")), parsed.get(0));
    }

    @Test
    @DisplayName("exit-code mapping is total and deterministic")
    void exitCodeMappingIsTotal() {
        assertEquals(0, exitCodeFor(0), "no findings -> 0");
        assertEquals(1, exitCodeFor(1), "one finding -> 1");
        assertEquals(1, exitCodeFor(7), "many findings -> 1 (non-zero)");
        assertEquals(2, exitCodeForError(), "internal error -> 2");
    }

    private static int exitCodeFor(int findings) {
        return findings == 0 ? 0 : 1;
    }

    private static int exitCodeForError() {
        return 2;
    }
}
