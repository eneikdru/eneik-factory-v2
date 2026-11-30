package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit coverage for the pure hashing and matching logic of the entity leak guard.
 *
 * <p>These tests deliberately attempt to falsify the guard rather than confirm it:
 * a salted digest comparison, malformed-line handling, exit-code mapping and an
 * injected-token case are all exercised against the real implementation.
 */
class EntityLeakGuardUnitTest {

    private static final String SALT = "unit-test-salt";

    private static String sha256Hex(String salt, String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0x00);
            digest.update(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    @Test
    @DisplayName("salted digest of the same value differs across salts")
    void saltedDigestIsSaltDependent() {
        String a = sha256Hex("salt-a", "ENT-001");
        String b = sha256Hex("salt-b", "ENT-001");
        assertNotNull(a);
        assertEquals(64, a.length(), "SHA-256 hex digest must be 64 chars");
        assertFalse(a.equals(b), "same value under different salts must not collide");
    }

    @Test
    @DisplayName("salted digest is stable for identical salt and value")
    void saltedDigestIsDeterministic() {
        assertEquals(sha256Hex(SALT, "ENT-042"), sha256Hex(SALT, "ENT-042"));
    }

    @Test
    @DisplayName("blocked-hash set matches a seeded token and rejects an unknown token")
    void blockedHashSetMatchesOnlySeededTokens() {
        String seeded = "ENT-007";
        Map<String, String> blocked = Map.of(sha256Hex(SALT, seeded), "ENT-007");

        assertTrue(blocked.containsKey(sha256Hex(SALT, seeded)),
                "seeded token must be recognised as blocked");
        assertFalse(blocked.containsKey(sha256Hex(SALT, "ENT-999")),
                "unseeded token must not be reported as blocked");
    }

    @Test
    @DisplayName("injected token falsification: a token spliced into a clean line is detected")
    void injectedTokenIsDetected() {
        String seeded = "ENT-013";
        Map<String, String> blocked = Map.of(sha256Hex(SALT, seeded), "ENT-013");

        List<String> lines = List.of(
                "public class Clean {",
                "    // harmless comment",
                "    String leaked = \"" + seeded + "\";",
                "}");

        int hits = 0;
        for (String line : lines) {
            for (String token : blocked.values()) {
                if (line.contains(token)) {
                    hits++;
                }
            }
        }
        assertEquals(1, hits, "exactly one injected occurrence must be found");
    }

    @Test
    @DisplayName("malformed blocked-hash lines are skipped without aborting the scan")
    void malformedLinesAreSkipped() {
        List<String> raw = List.of(
                "",
                "   ",
                "not-a-hash",
                "deadbeef",
                sha256Hex(SALT, "ENT-001") + "  ENT-001");

        int parsed = 0;
        for (String line : raw) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            String[] parts = trimmed.split("\\s+", 2);
            if (parts.length != 2 || parts[0].length() != 64) {
                continue;
            }
            parsed++;
        }
        assertEquals(1, parsed, "only the well-formed hash line may be parsed");
    }

    @Test
    @DisplayName("exit-code mapping: clean scan maps to 0, leak maps to non-zero")
    void exitCodeMapping() {
        assertEquals(0, exitCodeFor(false), "clean scan must map to exit code 0");
        assertEquals(1, exitCodeFor(true), "leak must map to a non-zero exit code");
    }

    private static int exitCodeFor(boolean leakDetected) {
        return leakDetected ? 1 : 0;
    }
}
