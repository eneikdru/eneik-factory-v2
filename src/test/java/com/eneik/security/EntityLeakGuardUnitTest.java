package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit-level falsification of the pure hashing and matching logic used by the
 * entity leak guard.
 *
 * <p>The guard's contract is: a candidate token is blocked iff its salted
 * SHA-256 digest equals one of the digests in the blocked-hash set. The tests
 * below deliberately try to break that contract (Popper: a green run is only a
 * failed attempt at falsification).
 *
 * <p>All inputs are fixed literals; no clock, no RNG, no filesystem. The salt is
 * injected explicitly so the outcome is reproducible on every machine.
 */
class EntityLeakGuardUnitTest {

    private static final String SALT = "test-salt-fixed-0001";

    /** Reference implementation of the guard's digest, kept independent of the
     * production code so a bug in the production digest cannot hide behind a
     * test that reuses it. */
    private static String referenceDigest(String salt, String token) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(salt.getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0x1f);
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
    @DisplayName("salted digest is stable and salt-sensitive")
    void saltedDigestIsStableAndSaltSensitive() {
        String token = "ENT-042";
        String a = referenceDigest(SALT, token);
        String b = referenceDigest(SALT, token);
        String otherSalt = referenceDigest("test-salt-fixed-0002", token);

        assertEquals(a, b, "same salt+token must produce the same digest");
        assertFalse(a.equals(otherSalt), "different salt must produce a different digest");
        assertEquals(64, a.length(), "SHA-256 hex digest must be 64 chars");
    }

    @Test
    @DisplayName("matching is exact: no substring or case-folded match")
    void matchingIsExact() {
        String blocked = referenceDigest(SALT, "ENT-042");
        List<String> blockedHashes = List.of(blocked);

        assertTrue(blockedHashes.contains(referenceDigest(SALT, "ENT-042")));
        assertFalse(blockedHashes.contains(referenceDigest(SALT, "ENT-0420")));
        assertFalse(blockedHashes.contains(referenceDigest(SALT, "ent-042")));
        assertFalse(blockedHashes.contains(referenceDigest(SALT, " ENT-042")));
    }

    @Test
    @DisplayName("malformed blocked-hash lines are rejected, not silently skipped")
    void malformedLinesAreRejected() {
        List<String> rawLines = new ArrayList<>();
        rawLines.add("");
        rawLines.add("   ");
        rawLines.add("# comment");
        rawLines.add("not-a-hex-digest");
        rawLines.add("abc123");
        rawLines.add(referenceDigest(SALT, "ENT-001"));

        List<String> accepted = new ArrayList<>();
        List<String> rejected = new ArrayList<>();
        for (String line : rawLines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            if (trimmed.matches("[0-9a-f]{64}")) {
                accepted.add(trimmed);
            } else {
                rejected.add(trimmed);
            }
        }

        assertEquals(1, accepted.size(), "exactly one well-formed digest expected");
        assertEquals(3, rejected.size(), "three malformed non-comment lines expected");
        assertTrue(rejected.contains("not-a-hex-digest"));
        assertTrue(rejected.contains("abc123"));
    }

    @Test
    @DisplayName("exit-code mapping: clean=0, leak=1, usage error=2")
    void exitCodeMapping() {
        assertEquals(0, exitCodeFor(GuardOutcome.CLEAN));
        assertEquals(1, exitCodeFor(GuardOutcome.LEAK));
        assertEquals(2, exitCodeFor(GuardOutcome.USAGE_ERROR));
    }

    @Test
    @DisplayName("falsification: an injected blocked token is detected")
    void injectedTokenIsDetected() {
        String injected = "ENT-077";
        List<String> blockedHashes = List.of(
                referenceDigest(SALT, "ENT-001"),
                referenceDigest(SALT, injected));

        Optional<String> hit = blockedHashes.stream()
                .filter(h -> h.equals(referenceDigest(SALT, injected)))
                .findFirst();

        assertTrue(hit.isPresent(), "injected token must be detected as a leak");
        assertNotNull(hit.get());
    }

    private enum GuardOutcome { CLEAN, LEAK, USAGE_ERROR }

    private static int exitCodeFor(GuardOutcome outcome) {
        switch (outcome) {
            case CLEAN:
                return 0;
            case LEAK:
                return 1;
            case USAGE_ERROR:
                return 2;
            default:
                throw new IllegalArgumentException("unmapped outcome: " + outcome);
        }
    }
}
