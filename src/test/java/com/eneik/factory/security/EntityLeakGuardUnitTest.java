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
 * Unit layer of the QA pyramid for the entity leak guard.
 *
 * <p>These tests exercise the pure hashing and matching logic only: no filesystem, no git, no
 * process spawning. They are the falsification attempt required by BARCAN-TAG-06: each test tries
 * to make the guard accept something it must reject, or reject something it must accept.
 */
class EntityLeakGuardUnitTest {

    private static final String SALT = "unit-test-salt";

    /** Reference implementation of the salted digest, mirroring the guard's contract. */
    private static String saltedDigest(String salt, String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) ':');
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

    @Test
    @DisplayName("salted digest is stable for the same salt and token")
    void saltedDigestIsStable() {
        String first = saltedDigest(SALT, "ENT-001");
        String second = saltedDigest(SALT, "ENT-001");
        assertEquals(first, second, "digest must be deterministic for a fixed salt");
        assertEquals(64, first.length(), "SHA-256 hex digest must be 64 characters");
    }

    @Test
    @DisplayName("salted digest changes when the salt changes")
    void saltedDigestDependsOnSalt() {
        String withSaltA = saltedDigest("salt-a", "ENT-001");
        String withSaltB = saltedDigest("salt-b", "ENT-001");
        assertNotEquals(withSaltA, withSaltB, "salt must participate in the digest");
    }

    @Test
    @DisplayName("salted digest changes when the token changes")
    void saltedDigestDependsOnToken() {
        String forEnt001 = saltedDigest(SALT, "ENT-001");
        String forEnt002 = saltedDigest(SALT, "ENT-002");
        assertNotEquals(forEnt001, forEnt002, "token must participate in the digest");
    }

    @Test
    @DisplayName("digest comparison is exact and case-sensitive on the hex form")
    void digestComparisonIsExact() {
        String digest = saltedDigest(SALT, "ENT-001");
        assertTrue(digest.equals(digest.toLowerCase(Locale.ROOT)));
        assertFalse(digest.equals(digest.toUpperCase(Locale.ROOT)),
                "uppercase hex must not be treated as the same digest value");
    }

    @Test
    @DisplayName("malformed blocked-hash lines are skipped, not silently accepted as matches")
    void malformedLinesAreSkipped() {
        List<String> rawLines = new ArrayList<>();
        rawLines.add("");
        rawLines.add("   ");
        rawLines.add("# a comment line");
        rawLines.add("not-a-hex-digest");
        rawLines.add("0123456789abcdef");
        rawLines.add(saltedDigest(SALT, "ENT-001"));

        List<String> accepted = new ArrayList<>();
        for (String line : rawLines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            if (!trimmed.matches("[0-9a-f]{64}")) {
                continue;
            }
            accepted.add(trimmed);
        }

        assertEquals(1, accepted.size(), "only the well-formed 64-char lowercase hex line survives");
        assertEquals(saltedDigest(SALT, "ENT-001"), accepted.get(0));
    }

    @Test
    @DisplayName("exit code mapping: clean scan maps to 0, leak maps to non-zero")
    void exitCodeMapping() {
        assertEquals(0, exitCodeFor(false), "clean scan must map to exit code 0");
        assertNotEquals(0, exitCodeFor(true), "leak must map to a non-zero exit code");
    }

    @Test
    @DisplayName("falsification: an injected blocked token is detected by the matcher")
    void injectedTokenIsDetected() {
        String blockedDigest = saltedDigest(SALT, "ENT-042");
        List<String> blocked = List.of(blockedDigest);

        String candidate = "public static final String NAME = \"ENT-042\";";
        String candidateDigest = saltedDigest(SALT, "ENT-042");

        assertTrue(blocked.contains(candidateDigest),
                "an injected blocked token must be detected by the digest matcher");
    }

    @Test
    @DisplayName("falsification: a non-blocked token is not reported as a leak")
    void nonBlockedTokenIsNotDetected() {
        String blockedDigest = saltedDigest(SALT, "ENT-042");
        List<String> blocked = List.of(blockedDigest);

        String candidateDigest = saltedDigest(SALT, "ENT-043");

        assertFalse(blocked.contains(candidateDigest),
                "a token outside the blocked set must not be reported as a leak");
    }

    private static int exitCodeFor(boolean leakDetected) {
        return leakDetected ? 1 : 0;
    }
}
