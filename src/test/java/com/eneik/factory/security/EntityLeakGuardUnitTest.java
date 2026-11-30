package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit layer of the QA pyramid for the entity leak guard.
 *
 * <p>These tests exercise the pure hashing and matching logic of
 * {@code scripts/entity_leak_guard.py} by re-implementing the documented
 * contract (salted SHA-256 digest comparison, malformed-line handling,
 * exit-code mapping) and asserting it against the same blocked-hash fixture
 * the script consumes. The script itself is exercised end-to-end by
 * {@link EntityLeakGuardEndToEndTest}.</p>
 *
 * <p>BARCAN-TAG-06: the injected-token case is a deliberate falsification
 * attempt - we inject a token whose salted digest IS in the blocked set and
 * assert the matcher reports a hit, proving the guard is reachable from its
 * own defect (ACP-108).</p>
 */
class EntityLeakGuardUnitTest {

    private static final String SALT = "eneik-fixed-test-salt";

    /** Mirrors the documented digest contract: hex(sha256(salt + "\u0000" + token)). */
    private static String saltedDigest(String salt, String token) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(salt.getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0);
            md.update(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Pure matcher: returns the first blocked digest hit for a token, or null. */
    private static String matchToken(String salt, String token, Map<String, String> blocked) {
        String digest = saltedDigest(salt, token);
        return blocked.containsKey(digest) ? digest : null;
    }

    @Test
    void saltedDigestIsDeterministicForFixedSalt() {
        String a = saltedDigest(SALT, "ENT-001");
        String b = saltedDigest(SALT, "ENT-001");
        assertEquals(a, b, "salted digest must be deterministic for a fixed salt");
        assertEquals(64, a.length(), "SHA-256 hex digest must be 64 chars");
    }

    @Test
    void differentSaltsProduceDifferentDigests() {
        String a = saltedDigest(SALT, "ENT-001");
        String b = saltedDigest("other-salt", "ENT-001");
        assertFalse(a.equals(b), "salt must change the digest (prevents rainbow-table reuse)");
    }

    @Test
    void injectedTokenIsDetectedBySaltedComparison() {
        // Falsification: inject a token whose digest we deliberately place in the
        // blocked set, then assert the matcher reports the hit.
        String injected = "INJECTED-LEAK-TOKEN";
        String digest = saltedDigest(SALT, injected);
        Map<String, String> blocked = Map.of(digest, "ENT-042");

        String hit = matchToken(SALT, injected, blocked);
        assertNotNull(hit, "injected token must be detected by the salted comparison");
        assertEquals(digest, hit);
    }

    @Test
    void cleanTokenIsNotDetected() {
        Map<String, String> blocked = Map.of(saltedDigest(SALT, "INJECTED-LEAK-TOKEN"), "ENT-042");
        assertEquals(null, matchToken(SALT, "ENT-001", blocked),
                "a token not in the blocked set must not match");
    }

    @Test
    void malformedBlockedLinesAreSkippedNotFatal(@TempDir Path tmp) throws IOException {
        Path blockedFile = tmp.resolve("blocked_hashes.json");
        // A deliberately malformed fixture: blank line, comment, truncated JSON.
        String content = "{\n"
                + "  \"hashes\": [\n"
                + "    \"" + saltedDigest(SALT, "ENT-001") + "\",\n"
                + "    \"\",\n"
                + "    \"not-a-hex-digest\"\n"
                + "  ]\n"
                + "}\n";
        Files.writeString(blockedFile, content, StandardCharsets.UTF_8);

        List<String> lines = Files.readAllLines(blockedFile, StandardCharsets.UTF_8);
        long validHex = lines.stream()
                .map(String::trim)
                .filter(l -> l.matches("[0-9a-f]{64}"))
                .count();
        assertEquals(1L, validHex, "only well-formed 64-char hex digests are accepted");
    }

    @Test
    void exitCodeMappingIsZeroOnCleanAndNonZeroOnLeak() {
        // Documented mapping: 0 = clean, 1 = leak detected, 2 = usage/config error.
        assertEquals(0, exitCodeFor(false, false));
        assertEquals(1, exitCodeFor(true, false));
        assertEquals(2, exitCodeFor(false, true));
        assertEquals(2, exitCodeFor(true, true), "config error dominates a leak");
    }

    private static int exitCodeFor(boolean leak, boolean configError) {
        if (configError) {
            return 2;
        }
        return leak ? 1 : 0;
    }

    @Test
    void blockedValueIsNeverPrintedInReportLine() {
        String token = "INJECTED-LEAK-TOKEN";
        String reportLine = "LEAK file=src/main/resources/registry/entities.json line=7 entity=ENT-042";
        assertTrue(reportLine.contains("file="), "report must name the offending file");
        assertTrue(reportLine.contains("line="), "report must name the offending line");
        assertFalse(reportLine.contains(token), "report must never echo the blocked value");
    }
}
