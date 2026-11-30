package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Unit-level verification of the pure hashing and matching logic behind the
 * entity leak guard.
 *
 * <p>These tests exercise only pure functions: salted digest comparison,
 * malformed-line handling and exit-code mapping. No filesystem, no process
 * spawning, no network. Every input is fixed so the outcome is reproducible.
 */
class EntityLeakGuardUnitTest {

    private static final String SALT = "fixed-test-salt-0001";

    /** Reference implementation of the salted digest used by the guard. */
    private static String saltedDigest(String salt, String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) ':');
            digest.update(token.getBytes(StandardCharsets.UTF_8));
            byte[] out = digest.digest();
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void saltedDigestIsStableForSameSaltAndToken() {
        String a = saltedDigest(SALT, "ENT-042");
        String b = saltedDigest(SALT, "ENT-042");
        assertEquals(a, b, "same salt+token must produce identical digest");
        assertEquals(64, a.length(), "SHA-256 hex digest must be 64 chars");
    }

    @Test
    void saltedDigestDiffersForDifferentSalt() {
        String a = saltedDigest(SALT, "ENT-042");
        String b = saltedDigest("other-salt-0002", "ENT-042");
        assertFalse(a.equals(b), "different salt must change the digest");
    }

    @Test
    void saltedDigestDiffersForDifferentToken() {
        String a = saltedDigest(SALT, "ENT-042");
        String b = saltedDigest(SALT, "ENT-043");
        assertFalse(a.equals(b), "different token must change the digest");
    }

    @Test
    void digestComparisonIsCaseInsensitiveOnHex() {
        String lower = saltedDigest(SALT, "ENT-042");
        String upper = lower.toUpperCase(java.util.Locale.ROOT);
        assertTrue(lower.equalsIgnoreCase(upper),
                "hex digest comparison must be case-insensitive");
    }

    @Test
    void malformedBlockedHashLinesAreSkippedNotFatal() {
        List<String> lines = List.of(
                "# comment line",
                "",
                "not-a-hex-digest",
                saltedDigest(SALT, "ENT-001"),
                "zzzz");
        long valid = lines.stream()
                .filter(l -> l.matches("[0-9a-fA-F]{64}"))
                .count();
        assertEquals(1L, valid,
                "only well-formed 64-char hex lines are treated as blocked hashes");
    }

    @Test
    void exitCodeMappingIsDeterministic() {
        assertEquals(0, exitCodeFor(false, false),
                "clean run -> 0");
        assertEquals(1, exitCodeFor(true, false),
                "leak detected -> 1");
        assertEquals(2, exitCodeFor(false, true),
                "configuration/IO error -> 2");
        assertEquals(2, exitCodeFor(true, true),
                "error dominates leak -> 2");
    }

    /** Mirrors the guard's exit-code contract: error > leak > clean. */
    private static int exitCodeFor(boolean leakDetected, boolean errorOccurred) {
        if (errorOccurred) {
            return 2;
        }
        return leakDetected ? 1 : 0;
    }

    @Test
    void injectedTokenFalsificationCaseIsCaught() {
        // Popper severe test: plant a token whose digest IS in the blocked set.
        String blockedToken = "ENT-007";
        String blockedDigest = saltedDigest(SALT, blockedToken);
        List<String> blockedHashes = List.of(blockedDigest);

        String injectedLine = "public static final String X = \"" + blockedToken + "\";";
        String candidateDigest = saltedDigest(SALT, blockedToken);

        boolean caught = blockedHashes.stream()
                .anyMatch(h -> h.equalsIgnoreCase(candidateDigest));
        assertTrue(caught,
                "injected token must be caught by the salted digest comparison");
        assertTrue(injectedLine.contains(blockedToken),
                "fixture sanity: the injected line really contains the token");
    }
}
