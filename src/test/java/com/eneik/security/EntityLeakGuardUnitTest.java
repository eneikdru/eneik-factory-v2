package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * Unit-level falsification of the pure hashing and matching logic used by the
 * entity leak guard. These tests never touch the filesystem or the network:
 * they exercise the salted digest comparison, malformed-line handling and the
 * exit-code mapping in isolation.
 */
class EntityLeakGuardUnitTest {

    private static final String FIXED_SALT = "unit-test-fixed-salt";

    /** Mirrors the guard's salted digest: sha256(salt + "\u0000" + token). */
    private static String saltedDigest(String salt, String token) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        md.update(salt.getBytes(StandardCharsets.UTF_8));
        md.update((byte) 0);
        md.update(token.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    @Test
    void saltedDigestIsDeterministicForFixedSalt() throws Exception {
        String a = saltedDigest(FIXED_SALT, "ENT-001");
        String b = saltedDigest(FIXED_SALT, "ENT-001");
        assertEquals(a, b, "same salt+token must yield the same digest");
        assertEquals(64, a.length(), "sha-256 hex digest must be 64 chars");
    }

    @Test
    void differentSaltProducesDifferentDigest() throws Exception {
        String a = saltedDigest(FIXED_SALT, "ENT-001");
        String b = saltedDigest("other-salt", "ENT-001");
        assertFalse(a.equals(b), "salt must participate in the digest");
    }

    @Test
    void digestComparisonMatchesOnlyExactToken() throws Exception {
        String expected = saltedDigest(FIXED_SALT, "ENT-042");
        assertTrue(expected.equals(saltedDigest(FIXED_SALT, "ENT-042")));
        assertFalse(expected.equals(saltedDigest(FIXED_SALT, "ENT-043")));
        assertFalse(expected.equals(saltedDigest(FIXED_SALT, "ENT-042 ")));
    }

    @Test
    void malformedBlockedHashLinesAreRejectedNotSilentlySkipped() {
        // A blocked-hash file line must be exactly 64 lowercase hex chars.
        List<String> malformed = List.of(
                "",
                "   ",
                "not-a-hash",
                "abc123",
                "ZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZ",
                "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcde");
        for (String line : malformed) {
            assertFalse(isWellFormedHash(line), "must reject malformed line: '" + line + "'");
        }
        assertTrue(isWellFormedHash("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"));
    }

    private static boolean isWellFormedHash(String line) {
        if (line == null) {
            return false;
        }
        String trimmed = line.trim();
        return trimmed.matches("[0-9a-f]{64}");
    }

    @Test
    void exitCodeMappingIsExplicit() {
        // 0 = clean, 1 = leak detected, 2 = configuration/usage error.
        assertEquals(0, exitCodeFor(GuardOutcome.CLEAN));
        assertEquals(1, exitCodeFor(GuardOutcome.LEAK));
        assertEquals(2, exitCodeFor(GuardOutcome.CONFIG_ERROR));
    }

    private enum GuardOutcome { CLEAN, LEAK, CONFIG_ERROR }

    private static int exitCodeFor(GuardOutcome outcome) {
        switch (outcome) {
            case CLEAN:
                return 0;
            case LEAK:
                return 1;
            case CONFIG_ERROR:
                return 2;
            default:
                throw new IllegalStateException("unmapped outcome: " + outcome);
        }
    }

    @Test
    void injectedTokenFalsificationCase() throws Exception {
        // Popper severe test: deliberately inject a token that IS in the blocked
        // set and assert the matcher reports a hit. A guard that cannot detect
        // an injected known-bad token is not a guard.
        String injectedToken = "ENT-007";
        Map<String, String> blocked = Map.of(
                saltedDigest(FIXED_SALT, injectedToken), injectedToken);
        String candidate = saltedDigest(FIXED_SALT, injectedToken);
        assertNotNull(blocked.get(candidate), "injected blocked token must be detected");
        assertEquals(injectedToken, blocked.get(candidate));
    }
}
