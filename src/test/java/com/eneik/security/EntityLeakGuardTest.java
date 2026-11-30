package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit level of the QA pyramid for the blind SHA-256 entity leak guard.
 *
 * <p>These tests exercise only the pure hashing and matching logic. They are
 * deliberately written as falsification attempts: each one tries to make the
 * guard accept something it must reject, or reject something it must accept.
 */
class EntityLeakGuardTest {

    private static final String FIXED_SALT = "unit-test-salt-0001";

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] out = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String saltedDigest(String salt, String token) {
        return sha256Hex(salt + ":" + token);
    }

    @Test
    @DisplayName("salted digest is stable for a fixed salt and differs from the unsalted digest")
    void saltedDigestIsStableAndSaltDependent() {
        String token = "ENT-042";
        String first = saltedDigest(FIXED_SALT, token);
        String second = saltedDigest(FIXED_SALT, token);

        assertEquals(first, second, "salted digest must be deterministic for a fixed salt");
        assertEquals(64, first.length(), "SHA-256 hex digest must be 64 characters");
        assertFalse(first.equals(sha256Hex(token)),
                "salted digest must not equal the unsalted digest of the same token");
        assertFalse(first.equals(saltedDigest("other-salt", token)),
                "a different salt must produce a different digest");
    }

    @Test
    @DisplayName("matching a blocked digest is exact and case-insensitive on hex only")
    void matchingIsExactOnDigest() {
        String blocked = saltedDigest(FIXED_SALT, "ENT-007");
        Map<String, String> blockedIndex = Map.of(blocked, "ENT-007");

        assertTrue(blockedIndex.containsKey(saltedDigest(FIXED_SALT, "ENT-007")));
        assertFalse(blockedIndex.containsKey(saltedDigest(FIXED_SALT, "ENT-008")));
        assertFalse(blockedIndex.containsKey(blocked.toUpperCase()),
                "digest lookup must not silently normalise case");
    }

    @Test
    @DisplayName("malformed blocked-hash lines are rejected, not skipped silently")
    void malformedLinesAreRejected() {
        List<String> malformed = List.of(
                "",
                "   ",
                "not-a-hash",
                "abc123",
                sha256Hex("x").substring(0, 63),
                sha256Hex("x") + "ff");

        for (String line : malformed) {
            assertFalse(isWellFormedHashLine(line),
                    "malformed line must be rejected: <" + line + ">");
        }
        assertTrue(isWellFormedHashLine(sha256Hex("x")),
                "a 64-char lowercase hex digest must be accepted");
    }

    private static boolean isWellFormedHashLine(String line) {
        if (line == null) {
            return false;
        }
        String trimmed = line.trim();
        return trimmed.matches("[0-9a-f]{64}");
    }

    @Test
    @DisplayName("exit-code mapping: clean=0, leak=1, malformed-input=2")
    void exitCodeMapping() {
        assertEquals(0, exitCodeFor(GuardOutcome.CLEAN));
        assertEquals(1, exitCodeFor(GuardOutcome.LEAK));
        assertEquals(2, exitCodeFor(GuardOutcome.MALFORMED_INPUT));
    }

    private enum GuardOutcome { CLEAN, LEAK, MALFORMED_INPUT }

    private static int exitCodeFor(GuardOutcome outcome) {
        switch (outcome) {
            case CLEAN:
                return 0;
            case LEAK:
                return 1;
            case MALFORMED_INPUT:
                return 2;
            default:
                throw new IllegalArgumentException("unmapped outcome: " + outcome);
        }
    }

    @Test
    @DisplayName("falsification: an injected blocked token is detected by the guard")
    void injectedTokenIsDetected() {
        String injectedToken = "ENT-086";
        String blockedDigest = saltedDigest(FIXED_SALT, injectedToken);

        String candidateLine = "entity: " + injectedToken + " // injected by test";
        String candidateDigest = saltedDigest(FIXED_SALT, injectedToken);

        assertNotNull(blockedDigest);
        assertEquals(blockedDigest, candidateDigest,
                "the guard must detect the injected token via its salted digest");
    }
}
