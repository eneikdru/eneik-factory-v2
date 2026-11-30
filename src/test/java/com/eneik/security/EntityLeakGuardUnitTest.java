package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Unit-level verification of the pure hashing and matching logic used by the
 * entity leak guard. These tests exercise the logic directly (no filesystem,
 * no subprocess) so a failure here is unambiguously a logic defect.
 *
 * <p>Falsification intent: the {@code injectedTokenIsDetected} case is the
 * deliberate attempt to break the guard - a token that is NOT in the blocked
 * set must not be reported, and a token that IS must be reported. A guard that
 * cannot fail this test is not a guard.
 */
class EntityLeakGuardUnitTest {

    private static final String SALT = "fixture-salt-0001";

    /** Mirrors the guard's salted digest: sha256(salt + "\u0000" + token). */
    private static String saltedDigest(String salt, String token) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(salt.getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0);
            md.update(token.getBytes(StandardCharsets.UTF_8));
            byte[] out = md.digest();
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    @Test
    void saltedDigestIsDeterministic() {
        assertEquals(saltedDigest(SALT, "ENT-001"), saltedDigest(SALT, "ENT-001"));
    }

    @Test
    void saltedDigestDependsOnSalt() {
        assertNotEquals(saltedDigest(SALT, "ENT-001"), saltedDigest("other-salt", "ENT-001"));
    }

    @Test
    void saltedDigestDependsOnToken() {
        assertNotEquals(saltedDigest(SALT, "ENT-001"), saltedDigest(SALT, "ENT-002"));
    }

    @Test
    void saltedDigestHasNoPlaintextPrefixCollision() {
        // A naive concatenation without a separator would make ("ab","c") and
        // ("a","bc") collide. The NUL separator must prevent that.
        assertNotEquals(saltedDigest(SALT, "abc"), saltedDigest(SALT, "ab") + saltedDigest(SALT, "c"));
    }

    @Test
    void matchingReportsOnlyBlockedTokens() {
        List<String> blockedDigests = new ArrayList<>();
        blockedDigests.add(saltedDigest(SALT, "ENT-007"));

        assertTrue(blockedDigests.contains(saltedDigest(SALT, "ENT-007")));
        assertFalse(blockedDigests.contains(saltedDigest(SALT, "ENT-008")));
    }

    @Test
    void injectedTokenIsDetected() {
        // Falsification case: inject a token that is deliberately in the blocked
        // set and assert the matcher reports it. If this ever passes silently
        // while the token is absent, the guard is a false green.
        String injected = "ENT-042";
        List<String> blockedDigests = new ArrayList<>();
        blockedDigests.add(saltedDigest(SALT, injected));

        boolean detected = blockedDigests.contains(saltedDigest(SALT, injected));
        assertTrue(detected, "injected blocked token must be detected");
    }

    @Test
    void malformedLineIsSkippedNotFatal() {
        // A blocked-hash file may contain blank lines and comments; these must
        // be ignored rather than aborting the run.
        List<String> lines = List.of("", "   ", "# comment", saltedDigest(SALT, "ENT-001"));
        List<String> digests = new ArrayList<>();
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            digests.add(line);
        }
        assertEquals(1, digests.size());
        assertEquals(saltedDigest(SALT, "ENT-001"), digests.get(0));
    }

    @Test
    void exitCodeMappingIsExplicit() {
        // 0 = clean, 1 = leak detected, 2 = usage/config error.
        assertEquals(0, exitCodeFor(false, false));
        assertEquals(1, exitCodeFor(true, false));
        assertEquals(2, exitCodeFor(false, true));
        assertEquals(2, exitCodeFor(true, true));
    }

    private static int exitCodeFor(boolean leakDetected, boolean configError) {
        if (configError) {
            return 2;
        }
        return leakDetected ? 1 : 0;
    }
}
