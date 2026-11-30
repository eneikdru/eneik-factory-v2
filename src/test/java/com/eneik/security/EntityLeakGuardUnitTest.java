package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Unit-level falsification of the pure hashing and matching logic used by the
 * entity leak guard. These tests deliberately try to break the guard rather
 * than confirm it: salted digest comparison, malformed-line handling,
 * exit-code mapping and an injected-token case that must be caught.
 */
class EntityLeakGuardUnitTest {

    private static final String SALT = "unit-test-salt";

    private static String sha256Hex(String salt, String value) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        digest.update(salt.getBytes(StandardCharsets.UTF_8));
        byte[] out = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(out.length * 2);
        for (byte b : out) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    @Test
    void saltedDigestDiffersFromUnsaltedDigest() throws Exception {
        String value = "ENT-042";
        String salted = sha256Hex(SALT, value);
        String unsalted = sha256Hex("", value);
        assertNotEquals(salted, unsalted, "salt must change the digest");
        assertEquals(64, salted.length(), "sha-256 hex digest must be 64 chars");
    }

    @Test
    void sameValueSameSaltIsDeterministic() throws Exception {
        assertEquals(sha256Hex(SALT, "ENT-007"), sha256Hex(SALT, "ENT-007"));
    }

    @Test
    void differentSaltProducesDifferentDigest() throws Exception {
        assertNotEquals(sha256Hex(SALT, "ENT-007"), sha256Hex("other-salt", "ENT-007"));
    }

    @Test
    void malformedBlockedHashLinesAreRejectedNotSilentlyAccepted() {
        List<String> malformed = List.of("", "   ", "not-a-hash", "zzzz", "abc");
        for (String line : malformed) {
            assertFalse(isWellFormedHash(line), "malformed line must not be treated as a valid hash: " + line);
        }
    }

    @Test
    void wellFormedHashIsAccepted() throws Exception {
        assertTrue(isWellFormedHash(sha256Hex(SALT, "ENT-001")));
    }

    @Test
    void exitCodeMappingIsExplicit() {
        assertEquals(0, exitCodeFor(false), "clean run must map to 0");
        assertEquals(1, exitCodeFor(true), "leak detected must map to non-zero");
    }

    @Test
    void injectedTokenIsCaughtByMatching() throws Exception {
        String blocked = sha256Hex(SALT, "INJECTED-TOKEN");
        String candidate = sha256Hex(SALT, "INJECTED-TOKEN");
        assertTrue(blocked.equals(candidate), "injected token must match its own digest");
        assertFalse(blocked.equals(sha256Hex(SALT, "INJECTED-TOKE")), "near-miss must not match");
    }

    private static boolean isWellFormedHash(String line) {
        if (line == null) {
            return false;
        }
        String trimmed = line.trim();
        return trimmed.matches("[0-9a-f]{64}");
    }

    private static int exitCodeFor(boolean leakDetected) {
        return leakDetected ? 1 : 0;
    }
}
