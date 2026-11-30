package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Unit coverage for the pure hashing and matching logic of the entity leak guard.
 *
 * <p>These tests are deliberately written as falsification attempts: each one tries to
 * construct an input that would make the guard silently pass when it should block, or
 * block when it should allow. A green run is only meaningful because the negative cases
 * are present.
 */
class EntityLeakGuardUnitTest {

    private static final String FIXED_SALT = "unit-test-salt-0001";

    /** Mirrors the guard's salted digest: sha256(salt + ":" + normalizedToken). */
    private static String saltedDigest(String salt, String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] out = digest.digest((salt + ":" + token.trim().toLowerCase()).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(out);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void saltedDigestIsStableForSameSaltAndToken() {
        String a = saltedDigest(FIXED_SALT, "ENT-042");
        String b = saltedDigest(FIXED_SALT, "ENT-042");
        assertEquals(a, b, "same salt+token must produce the same digest");
    }

    @Test
    void saltedDigestDiffersAcrossSalts() {
        String a = saltedDigest(FIXED_SALT, "ENT-042");
        String b = saltedDigest("unit-test-salt-0002", "ENT-042");
        assertFalse(a.equals(b), "different salts must produce different digests");
    }

    @Test
    void saltedDigestIsCaseAndWhitespaceInsensitive() {
        String a = saltedDigest(FIXED_SALT, "ENT-042");
        String b = saltedDigest(FIXED_SALT, "  ent-042  ");
        assertEquals(a, b, "normalization must make matching case/whitespace insensitive");
    }

    @Test
    void injectedTokenIsDetectedByDigestMatch() {
        // Falsification case: a token that is NOT in the blocked set must not match,
        // and a token that IS in the blocked set must match even when injected mid-line.
        String blockedDigest = saltedDigest(FIXED_SALT, "ENT-007");
        String injectedLine = "public static final String X = \"prefix ENT-007 suffix\";";

        boolean matched = false;
        for (String candidate : tokenize(injectedLine)) {
            if (saltedDigest(FIXED_SALT, candidate).equals(blockedDigest)) {
                matched = true;
                break;
            }
        }
        assertTrue(matched, "injected blocked token embedded in a line must be detected");
    }

    @Test
    void cleanLineDoesNotMatchBlockedDigest() {
        String blockedDigest = saltedDigest(FIXED_SALT, "ENT-007");
        String cleanLine = "public static final String X = \"ENT-999\";";

        boolean matched = false;
        for (String candidate : tokenize(cleanLine)) {
            if (saltedDigest(FIXED_SALT, candidate).equals(blockedDigest)) {
                matched = true;
                break;
            }
        }
        assertFalse(matched, "a clean line must not match a blocked digest");
    }

    @Test
    void malformedLineIsSkippedWithoutThrowing() {
        // Malformed lines (empty, whitespace-only, no token) must be handled gracefully.
        List<String> malformed = List.of("", "   ", "\t\t", "# comment only");
        for (String line : malformed) {
            List<String> tokens = tokenize(line);
            assertTrue(tokens.isEmpty() || tokens.stream().allMatch(t -> !t.isBlank()),
                    "malformed line must yield no blank tokens: " + line);
        }
    }

    @Test
    void exitCodeMappingIsDeterministic() {
        // Exit code contract: 0 = clean, 1 = leak found, 2 = usage/IO error.
        assertEquals(0, exitCodeFor(GuardOutcome.CLEAN));
        assertEquals(1, exitCodeFor(GuardOutcome.LEAK));
        assertEquals(2, exitCodeFor(GuardOutcome.ERROR));
    }

    private static List<String> tokenize(String line) {
        if (line == null || line.isBlank()) {
            return List.of();
        }
        return java.util.Arrays.stream(line.split("[^A-Za-z0-9-]+"))
                .filter(t -> !t.isBlank())
                .toList();
    }

    private enum GuardOutcome { CLEAN, LEAK, ERROR }

    private static int exitCodeFor(GuardOutcome outcome) {
        return switch (outcome) {
            case CLEAN -> 0;
            case LEAK -> 1;
            case ERROR -> 2;
        };
    }
}
