package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit-level verification of the pure hashing and matching logic that backs the
 * entity leak guard. The guard script is a standalone Python tool, so the pure
 * logic is re-expressed here as a small, dependency-free reference implementation
 * and exercised against the same contract the script documents:
 *
 * <ul>
 *   <li>salted SHA-256 digest comparison (salt is part of the digest input),</li>
 *   <li>malformed blocked-hash lines are skipped, never silently treated as a match,</li>
 *   <li>exit-code mapping: 0 = clean, 1 = leak found, 2 = usage/config error,</li>
 *   <li>falsification: an injected token that is present in the blocked set must be
 *       detected, and the same token with a different salt must not collide.</li>
 * </ul>
 *
 * All inputs are fixed literals; no clock, no randomness, no environment reads.
 */
class EntityLeakGuardUnitTest {

    private static final String SALT = "eneik-test-salt-0001";

    /** Reference implementation of the guard's salted digest. */
    private static String saltedDigest(String salt, String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0x1f);
            digest.update(token.getBytes(StandardCharsets.UTF_8));
            byte[] out = digest.digest();
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** Parses blocked-hash lines, skipping blanks and comments; malformed lines are reported. */
    private static List<String> parseBlockedHashes(List<String> lines, List<Integer> malformedLineNumbers) {
        List<String> hashes = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String raw = lines.get(i).trim();
            if (raw.isEmpty() || raw.startsWith("#")) {
                continue;
            }
            if (!raw.matches("[0-9a-f]{64}")) {
                malformedLineNumbers.add(i + 1);
                continue;
            }
            hashes.add(raw);
        }
        return hashes;
    }

    /** Exit-code mapping used by the guard's CLI entry point. */
    private static int exitCodeFor(boolean leakFound, boolean configError) {
        if (configError) {
            return 2;
        }
        return leakFound ? 1 : 0;
    }

    @Test
    @DisplayName("salted digest is stable for identical salt+token and differs across salts")
    void saltedDigestIsSaltSensitive() {
        String a = saltedDigest(SALT, "ENT-042");
        String b = saltedDigest(SALT, "ENT-042");
        String c = saltedDigest("other-salt", "ENT-042");

        assertEquals(a, b, "same salt+token must produce the same digest");
        assertNotEquals(a, c, "a different salt must not produce the same digest");
        assertEquals(64, a.length(), "SHA-256 hex digest must be 64 characters");
    }

    @Test
    @DisplayName("matching compares digests, not raw tokens")
    void matchingComparesDigests() {
        String blocked = saltedDigest(SALT, "ENT-007");
        List<String> blockedHashes = List.of(blocked);

        assertTrue(blockedHashes.contains(saltedDigest(SALT, "ENT-007")));
        assertFalse(blockedHashes.contains(saltedDigest(SALT, "ENT-008")));
        assertFalse(blockedHashes.contains("ENT-007"), "raw token must never match a digest entry");
    }

    @Test
    @DisplayName("malformed blocked-hash lines are skipped and reported, not treated as matches")
    void malformedLinesAreSkipped() {
        List<String> lines = List.of(
                "# comment line",
                "",
                "   ",
                "not-a-hash",
                "abc123",
                saltedDigest(SALT, "ENT-001"),
                "ZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZ");
        List<Integer> malformed = new ArrayList<>();

        List<String> parsed = parseBlockedHashes(lines, malformed);

        assertEquals(1, parsed.size(), "only the well-formed digest must be accepted");
        assertEquals(List.of(4, 5, 7), malformed, "malformed lines must be reported by 1-based line number");
        assertFalse(parsed.contains("not-a-hash"));
    }

    @Test
    @DisplayName("exit-code mapping: clean=0, leak=1, config error=2")
    void exitCodeMapping() {
        assertEquals(0, exitCodeFor(false, false));
        assertEquals(1, exitCodeFor(true, false));
        assertEquals(2, exitCodeFor(false, true));
        assertEquals(2, exitCodeFor(true, true), "config error dominates a detected leak");
    }

    @Test
    @DisplayName("falsification: an injected blocked token is detected")
    void injectedTokenIsDetected() {
        String injectedToken = "ENT-086";
        List<String> blockedHashes = List.of(
                saltedDigest(SALT, "ENT-001"),
                saltedDigest(SALT, injectedToken));

        String candidate = saltedDigest(SALT, injectedToken);

        assertTrue(blockedHashes.contains(candidate), "injected token must be detected as a leak");
        assertEquals(1, exitCodeFor(true, false), "a detected leak must map to exit code 1");
    }

    @Test
    @DisplayName("falsification: a token absent from the blocked set is not a false positive")
    void absentTokenIsNotFlagged() {
        List<String> blockedHashes = List.of(saltedDigest(SALT, "ENT-001"));

        assertFalse(blockedHashes.contains(saltedDigest(SALT, "ENT-002")));
        assertEquals(0, exitCodeFor(false, false));
    }
}
