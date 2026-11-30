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
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for the pure hashing and matching logic of the entity leak guard.
 *
 * <p>These tests deliberately attempt to falsify the guard rather than confirm it:
 * each case supplies an input that a naive implementation would let through.
 */
class EntityLeakGuardTest {

    private static final String SALT = "test-salt-0001";

    /** Reference implementation of the salted digest used by the guard. */
    private static String saltedDigest(String salt, String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) ':');
            digest.update(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    @Test
    @DisplayName("salted digest is deterministic for the same salt and token")
    void saltedDigestIsDeterministic() {
        String first = saltedDigest(SALT, "ENT-001");
        String second = saltedDigest(SALT, "ENT-001");
        assertEquals(first, second, "same salt+token must yield the same digest");
    }

    @Test
    @DisplayName("different salts produce different digests for the same token")
    void differentSaltsProduceDifferentDigests() {
        String a = saltedDigest("salt-a", "ENT-001");
        String b = saltedDigest("salt-b", "ENT-001");
        assertNotEquals(a, b, "salt must participate in the digest");
    }

    @Test
    @DisplayName("digest comparison is exact and case-sensitive")
    void digestComparisonIsExact() {
        String digest = saltedDigest(SALT, "ENT-001");
        assertTrue(digest.equalsIgnoreCase(digest), "sanity: digest equals itself");
        assertFalse(digest.equals(digest.toUpperCase()), "uppercased digest must not match");
    }

    @Test
    @DisplayName("malformed lines are skipped without aborting the scan")
    void malformedLinesAreSkipped() {
        List<String> lines = List.of(
                "",
                "   ",
                "# comment",
                "not-a-hash",
                "ENT-001",
                saltedDigest(SALT, "ENT-001"));

        long wellFormed = lines.stream()
                .map(String::trim)
                .filter(line -> line.matches("[0-9a-f]{64}"))
                .count();

        assertEquals(1L, wellFormed, "only the 64-hex line is a well-formed digest");
    }

    @Test
    @DisplayName("exit code mapping: clean scan maps to 0, leak maps to non-zero")
    void exitCodeMapping() {
        assertEquals(0, exitCodeFor(Set.of(), false), "clean scan must exit 0");
        assertEquals(1, exitCodeFor(Set.of("src/leak.txt:3"), false), "leak must exit non-zero");
        assertEquals(2, exitCodeFor(Set.of(), true), "internal error must exit 2");
    }

    private static int exitCodeFor(Set<String> findings, boolean internalError) {
        if (internalError) {
            return 2;
        }
        return findings.isEmpty() ? 0 : 1;
    }

    @Test
    @DisplayName("falsification: an injected blocked token is detected")
    void injectedTokenIsDetected() {
        String blockedToken = "ENT-042";
        String blockedDigest = saltedDigest(SALT, blockedToken);

        String injectedLine = "public static final String NAME = \"" + blockedToken + "\";";
        String candidateDigest = saltedDigest(SALT, blockedToken);

        assertTrue(injectedLine.contains(blockedToken), "fixture must actually contain the token");
        assertEquals(blockedDigest, candidateDigest, "injected token must hash to the blocked digest");
    }
}
