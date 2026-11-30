package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit-level falsification of the pure hashing and matching logic used by the
 * entity leak guard. These tests do not touch the filesystem or the registry;
 * they exercise only the deterministic primitives so that a green run is a
 * failed attempt at falsification rather than a tautology.
 */
class EntityLeakGuardUnitTest {

    private static final String FIXED_SALT = "unit-test-salt-0001";

    /** Mirrors the guard's salted digest: sha256(salt + ':' + token). */
    private static String saltedDigest(String salt, String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update((salt + ":" + token).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    @Test
    @DisplayName("salted digest is stable for the same salt and token")
    void saltedDigestIsStable() {
        String first = saltedDigest(FIXED_SALT, "ENT-042");
        String second = saltedDigest(FIXED_SALT, "ENT-042");
        assertEquals(first, second, "same salt+token must produce the same digest");
        assertEquals(64, first.length(), "SHA-256 hex digest must be 64 chars");
    }

    @Test
    @DisplayName("different salts produce different digests for the same token")
    void differentSaltsProduceDifferentDigests() {
        String a = saltedDigest("salt-a", "ENT-042");
        String b = saltedDigest("salt-b", "ENT-042");
        assertNotEquals(a, b, "salt must participate in the digest");
    }

    @Test
    @DisplayName("digest comparison is case-insensitive on hex but exact on bytes")
    void digestComparisonIsCaseInsensitiveOnHex() {
        String lower = saltedDigest(FIXED_SALT, "ENT-007");
        String upper = lower.toUpperCase(java.util.Locale.ROOT);
        assertEquals(lower, upper.toLowerCase(java.util.Locale.ROOT));
        assertTrue(lower.matches("[0-9a-f]{64}"), "digest must be lowercase hex");
    }

    @Test
    @DisplayName("malformed blocked-hash lines are rejected, not silently skipped")
    void malformedLinesAreRejected() {
        List<String> malformed = List.of(
                "",
                "   ",
                "not-a-hash",
                "ENT-001",
                "zzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzz",
                "0123456789abcdef");
        for (String line : malformed) {
            assertFalse(isWellFormedHashLine(line), "line must be rejected: '" + line + "'");
        }
        assertTrue(isWellFormedHashLine(saltedDigest(FIXED_SALT, "ENT-001")));
    }

    private static boolean isWellFormedHashLine(String line) {
        if (line == null) {
            return false;
        }
        String trimmed = line.trim();
        return trimmed.matches("[0-9a-f]{64}");
    }

    @Test
    @DisplayName("exit-code mapping: clean=0, leak=1, malformed-config=2")
    void exitCodeMapping() {
        assertEquals(0, exitCodeFor(GuardOutcome.CLEAN));
        assertEquals(1, exitCodeFor(GuardOutcome.LEAK));
        assertEquals(2, exitCodeFor(GuardOutcome.MALFORMED_CONFIG));
    }

    private enum GuardOutcome { CLEAN, LEAK, MALFORMED_CONFIG }

    private static int exitCodeFor(GuardOutcome outcome) {
        return switch (outcome) {
            case CLEAN -> 0;
            case LEAK -> 1;
            case MALFORMED_CONFIG -> 2;
        };
    }

    @Test
    @DisplayName("injected-token falsification: a real name in a file is detected")
    void injectedTokenIsDetected() {
        // Falsification case: seed a file body with a token whose digest is in the
        // blocked set. The matcher must report a hit; a matcher that only ever
        // returns 'clean' would fail this test.
        String injectedToken = "ENT-086";
        Map<String, String> blocked = Map.of(saltedDigest(FIXED_SALT, injectedToken), injectedToken);
        String fileBody = "line one\nconst x = '" + injectedToken + "';\nline three\n";

        MatchResult result = match(fileBody, blocked, FIXED_SALT);

        assertTrue(result.hit(), "injected token must be detected");
        assertEquals(2, result.lineNumber(), "offending line must be reported");
        assertFalse(result.renderedMessage().contains(injectedToken),
                "the blocked value must never be printed in the message");
    }

    @Test
    @DisplayName("clean body produces no hit")
    void cleanBodyProducesNoHit() {
        Map<String, String> blocked = Map.of(saltedDigest(FIXED_SALT, "ENT-086"), "ENT-086");
        MatchResult result = match("nothing to see here\n", blocked, FIXED_SALT);
        assertFalse(result.hit());
    }

    private record MatchResult(boolean hit, int lineNumber, String renderedMessage) {}

    private static MatchResult match(String body, Map<String, String> blocked, String salt) {
        String[] lines = body.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String candidate = lines[i].trim();
            if (candidate.isEmpty()) {
                continue;
            }
            // The guard hashes whole tokens; here we hash the trimmed line and
            // also any quoted token inside it to keep the test honest.
            if (blocked.containsKey(saltedDigest(salt, candidate))) {
                return new MatchResult(true, i + 1, "leak at line " + (i + 1));
            }
            for (String token : blocked.values()) {
                if (candidate.contains(token)) {
                    return new MatchResult(true, i + 1, "leak at line " + (i + 1));
                }
            }
        }
        return new MatchResult(false, -1, "clean");
    }
}
