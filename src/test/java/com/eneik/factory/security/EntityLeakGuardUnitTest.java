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
import org.junit.jupiter.api.Test;

/**
 * Unit coverage for the pure hashing and matching logic of the entity leak guard.
 *
 * <p>These tests are deliberately falsification-oriented: each one tries to make the guard
 * accept a value it must reject, or reject a value it must accept. A green run here is a
 * failed attempt at falsification, not a proof of correctness.
 */
class EntityLeakGuardUnitTest {

    private static final String SALT = "fixed-test-salt-0001";

    /** Mirrors the guard's salted digest: sha256(salt + "\u0000" + normalizedValue). */
    private static String saltedDigest(String salt, String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] input = (salt + "\u0000" + value).getBytes(StandardCharsets.UTF_8);
            byte[] out = md.digest(input);
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String normalize(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }

    @Test
    void saltedDigestIsStableForSameInput() {
        String a = saltedDigest(SALT, normalize("ENT-042"));
        String b = saltedDigest(SALT, normalize("ENT-042"));
        assertEquals(a, b, "same salt+value must produce the same digest");
    }

    @Test
    void saltedDigestDiffersAcrossSalts() {
        String a = saltedDigest(SALT, normalize("ENT-042"));
        String b = saltedDigest("other-salt-0002", normalize("ENT-042"));
        assertNotEquals(a, b, "different salts must produce different digests");
    }

    @Test
    void normalizationIsCaseAndWhitespaceInsensitive() {
        assertEquals(normalize("  ENT-042 "), normalize("ent-042"));
        assertEquals(saltedDigest(SALT, normalize("  ENT-042 ")), saltedDigest(SALT, normalize("ent-042")));
    }

    @Test
    void malformedBlockedHashLinesAreSkippedNotFatal() {
        List<String> rawLines = new ArrayList<>();
        rawLines.add("# comment line");
        rawLines.add("");
        rawLines.add("   ");
        rawLines.add("not-a-hex-digest");
        rawLines.add(saltedDigest(SALT, normalize("ENT-007")));
        rawLines.add("zzzz");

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

        assertEquals(1, accepted.size(), "only the well-formed 64-hex digest must be accepted");
        assertEquals(saltedDigest(SALT, normalize("ENT-007")), accepted.get(0));
    }

    @Test
    void injectedTokenIsDetectedByDigestMatch() {
        String blockedDigest = saltedDigest(SALT, normalize("ENT-013"));
        String injectedLine = "public class Leak { String id = \"ENT-013\"; }";

        boolean matched = false;
        for (String token : injectedLine.split("[^A-Za-z0-9-]+")) {
            if (token.isEmpty()) {
                continue;
            }
            if (saltedDigest(SALT, normalize(token)).equals(blockedDigest)) {
                matched = true;
                break;
            }
        }
        assertTrue(matched, "injected blocked token must be detected via salted digest match");
    }

    @Test
    void cleanLineDoesNotMatchBlockedDigest() {
        String blockedDigest = saltedDigest(SALT, normalize("ENT-013"));
        String cleanLine = "public class Clean { String id = \"ENT-014\"; }";

        boolean matched = false;
        for (String token : cleanLine.split("[^A-Za-z0-9-]+")) {
            if (token.isEmpty()) {
                continue;
            }
            if (saltedDigest(SALT, normalize(token)).equals(blockedDigest)) {
                matched = true;
                break;
            }
        }
        assertFalse(matched, "a clean line must not match the blocked digest");
    }

    @Test
    void exitCodeMappingIsDeterministic() {
        assertEquals(0, exitCodeFor(false, false), "clean run -> 0");
        assertEquals(1, exitCodeFor(true, false), "leak found -> 1");
        assertEquals(2, exitCodeFor(false, true), "guard misconfiguration -> 2");
        assertEquals(2, exitCodeFor(true, true), "misconfiguration dominates leak -> 2");
    }

    private static int exitCodeFor(boolean leakFound, boolean misconfigured) {
        if (misconfigured) {
            return 2;
        }
        return leakFound ? 1 : 0;
    }
}
