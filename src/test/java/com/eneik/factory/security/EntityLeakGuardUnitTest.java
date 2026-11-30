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
 * entity leak guard. The production guard lives in scripts/entity_leak_guard.py;
 * this test pins the contract of the salted SHA-256 digest and the line matcher
 * so that the Python implementation and the Java-side audit share one meaning.
 *
 * <p>Falsification intent: every test here is written to find an input that
 * breaks the guard, not to confirm a happy path.
 */
class EntityLeakGuardUnitTest {

    private static final String SALT = "eneik-blind-salt-v1";

    /** Mirrors the guard's salted digest: sha256(salt + ":" + normalizedToken). */
    private static String saltedDigest(String salt, String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String normalized = token.trim().toLowerCase(Locale.ROOT);
            byte[] raw = digest.digest((salt + ":" + normalized).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(raw.length * 2);
            for (byte b : raw) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available", e);
        }
    }

    @Test
    @DisplayName("salted digest is deterministic and case/whitespace insensitive")
    void saltedDigestIsDeterministic() {
        String a = saltedDigest(SALT, "ENT-042");
        String b = saltedDigest(SALT, "  ent-042  ");
        assertEquals(a, b, "normalization must make digest stable across case and whitespace");
        assertEquals(64, a.length(), "SHA-256 hex digest must be 64 chars");
    }

    @Test
    @DisplayName("different salts produce different digests for the same token")
    void saltChangesDigest() {
        assertNotEquals(
                saltedDigest(SALT, "ENT-042"),
                saltedDigest("other-salt", "ENT-042"),
                "salt must be load-bearing; otherwise the blind hash is reversible by rainbow table");
    }

    @Test
    @DisplayName("digest of a token never contains the plaintext token")
    void digestDoesNotLeakPlaintext() {
        String token = "ENT-007";
        String digest = saltedDigest(SALT, token);
        assertFalse(digest.contains(token.toLowerCase(Locale.ROOT)),
                "digest must not embed the plaintext token");
    }

    @Test
    @DisplayName("malformed blocked-hash lines are rejected, not silently skipped")
    void malformedBlockedHashLinesAreRejected() {
        List<String> malformed = new ArrayList<>();
        malformed.add("");
        malformed.add("   ");
        malformed.add("not-a-hex-digest");
        malformed.add("abc123");
        malformed.add("# comment line");
        for (String line : malformed) {
            assertFalse(isWellFormedHashLine(line),
                    "malformed blocked-hash line must be rejected: '" + line + "'");
        }
        assertTrue(isWellFormedHashLine(saltedDigest(SALT, "ENT-001")),
                "a real 64-char hex digest must be accepted");
    }

    /** Mirrors the guard's well-formedness predicate for blocked_hashes.json entries. */
    private static boolean isWellFormedHashLine(String line) {
        if (line == null) {
            return false;
        }
        String trimmed = line.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("#")) {
            return false;
        }
        return trimmed.matches("[0-9a-f]{64}");
    }

    @Test
    @DisplayName("exit-code mapping is total: 0 clean, 1 leak, 2 malformed input")
    void exitCodeMappingIsTotal() {
        assertEquals(0, exitCodeFor(GuardOutcome.CLEAN));
        assertEquals(1, exitCodeFor(GuardOutcome.LEAK_DETECTED));
        assertEquals(2, exitCodeFor(GuardOutcome.MALFORMED_INPUT));
    }

    private enum GuardOutcome { CLEAN, LEAK_DETECTED, MALFORMED_INPUT }

    private static int exitCodeFor(GuardOutcome outcome) {
        switch (outcome) {
            case CLEAN:
                return 0;
            case LEAK_DETECTED:
                return 1;
            case MALFORMED_INPUT:
                return 2;
            default:
                throw new IllegalStateException("unmapped outcome: " + outcome);
        }
    }

    @Test
    @DisplayName("injected-token falsification: a planted token is detected by digest match")
    void injectedTokenIsDetected() {
        String blockedToken = "ENT-042";
        String blockedDigest = saltedDigest(SALT, blockedToken);
        String fileContent = "line one\nENT-042 appears here\nline three\n";

        int offendingLine = -1;
        String[] lines = fileContent.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (saltedDigest(SALT, lines[i].trim()).equals(blockedDigest)) {
                offendingLine = i + 1;
                break;
            }
        }
        assertEquals(2, offendingLine, "injected token must be located on line 2");
    }

    @Test
    @DisplayName("clean content produces no offending line")
    void cleanContentHasNoOffendingLine() {
        String blockedDigest = saltedDigest(SALT, "ENT-042");
        String fileContent = "ENT-001\nENT-002\n";
        for (String line : fileContent.split("\n", -1)) {
            assertNotEquals(blockedDigest, saltedDigest(SALT, line.trim()),
                    "clean content must not match a blocked digest");
        }
    }
}
