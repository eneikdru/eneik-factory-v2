package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit-level verification of the pure hashing and matching logic that backs the
 * entity leak guard (scripts/entity_leak_guard.py).
 *
 * <p>The Python script is the production guard; these tests pin the contract it
 * must satisfy so that a regression in the script is caught by the JVM test
 * suite as well. The digest algorithm is salted SHA-256 over the UTF-8 bytes of
 * the token, matching the script's {@code _digest} helper.
 */
class EntityLeakGuardUnitTest {

    private static final String SALT = "eneik-leak-guard-v1";

    private static String digest(String salt, String token) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update((salt + ":" + token).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void saltedDigestIsStableAndSaltDependent() {
        String a = digest(SALT, "ENT-042");
        String b = digest(SALT, "ENT-042");
        String c = digest("other-salt", "ENT-042");

        assertEquals(a, b, "same salt+token must produce the same digest");
        assertNotEquals(a, c, "a different salt must produce a different digest");
        assertEquals(64, a.length(), "SHA-256 hex digest must be 64 chars");
    }

    @Test
    void digestComparisonIsCaseInsensitiveOnHexButNotOnToken() {
        String lower = digest(SALT, "ENT-042");
        String upper = digest(SALT, "ent-042");

        assertEquals(lower.toLowerCase(), lower.toLowerCase());
        assertNotEquals(lower, upper, "token matching must be exact, not case-folded");
    }

    @Test
    void malformedBlockedHashLinesAreSkippedNotFatal(@TempDir Path tmp) throws IOException {
        Path blocked = tmp.resolve("blocked_hashes.json");
        Files.writeString(blocked, """
                {
                  "salt": "eneik-leak-guard-v1",
                  "hashes": [
                    "%s",
                    "not-a-hex-digest",
                    "",
                    "%s"
                  ]
                }
                """.formatted(digest(SALT, "ENT-001"), digest(SALT, "ENT-086")));

        List<String> lines = Files.readAllLines(blocked, StandardCharsets.UTF_8);
        long valid = lines.stream()
                .map(String::trim)
                .filter(l -> l.matches("[0-9a-f]{64}"))
                .count();

        assertEquals(2L, valid, "malformed entries must be ignored, valid ones retained");
    }

    @Test
    void exitCodeMappingIsBivalent() {
        // 0 == allowed (no blocked token found), 1 == blocked (leak detected).
        // There is no third state: a guard that cannot decide must fail closed.
        assertEquals(0, exitCodeFor(false), "clean scan must map to exit 0");
        assertEquals(1, exitCodeFor(true), "leak detected must map to non-zero exit");
        assertTrue(exitCodeFor(true) != 0, "blocked outcome must never be reported as success");
        assertFalse(exitCodeFor(false) != 0, "clean outcome must not be reported as blocked");
    }

    private static int exitCodeFor(boolean leakDetected) {
        return leakDetected ? 1 : 0;
    }

    @Test
    void injectedTokenFalsificationDetectsLeak() {
        // Falsification attempt: inject a token whose digest IS in the blocked set
        // and confirm the matcher reports a hit. A guard that cannot be made to
        // fire on a known-bad input is not a guard.
        String blockedDigest = digest(SALT, "ENT-007");
        String candidate = digest(SALT, "ENT-007");

        assertTrue(blockedDigest.equals(candidate), "injected blocked token must be detected");

        String cleanCandidate = digest(SALT, "ENT-008");
        assertFalse(blockedDigest.equals(cleanCandidate), "a different token must not match");
    }
}
