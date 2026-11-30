package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit-level verification of the pure hashing and matching logic that backs the
 * entity leak guard. These tests exercise the algorithm directly (salted SHA-256
 * digest comparison, malformed blocked-hash line handling, exit-code mapping and
 * the injected-token falsification case) without touching the filesystem or git.
 *
 * <p>All inputs are fixed constants: no clock, no random source, no environment
 * lookup, so every assertion is reproducible on any machine.
 */
class EntityLeakGuardUnitTest {

    /** Fixed salt used by every test in this class; never derived from time or randomness. */
    private static final String FIXED_SALT = "eneik-test-salt-0001";

    /** A synthetic blocked token. It is not a real entity name; it exists only to be detected. */
    private static final String BLOCKED_TOKEN = "zz-blocked-token-fixture";

    /** A synthetic clean token that must never match the blocked digest. */
    private static final String CLEAN_TOKEN = "zz-clean-token-fixture";

    // ------------------------------------------------------------------
    // Salted digest comparison
    // ------------------------------------------------------------------

    @Test
    @DisplayName("salted digest of the blocked token matches the stored blocked hash")
    void saltedDigestMatchesStoredBlockedHash() {
        String stored = saltedDigest(BLOCKED_TOKEN, FIXED_SALT);
        assertTrue(LeakGuardLogic.matchesBlockedHash(BLOCKED_TOKEN, FIXED_SALT, List.of(stored)),
                "the blocked token must match its own salted digest");
    }

    @Test
    @DisplayName("salted digest is salt-dependent: same token, different salt, different digest")
    void saltedDigestIsSaltDependent() {
        String withSaltA = saltedDigest(BLOCKED_TOKEN, FIXED_SALT);
        String withSaltB = saltedDigest(BLOCKED_TOKEN, "eneik-test-salt-0002");
        assertNotEquals(withSaltA, withSaltB,
                "changing the salt must change the digest, otherwise the salt is not applied");
        assertFalse(LeakGuardLogic.matchesBlockedHash(BLOCKED_TOKEN, "eneik-test-salt-0002", List.of(withSaltA)),
                "a digest produced under a different salt must not match");
    }

    @Test
    @DisplayName("clean token does not match the blocked digest")
    void cleanTokenDoesNotMatch() {
        String stored = saltedDigest(BLOCKED_TOKEN, FIXED_SALT);
        assertFalse(LeakGuardLogic.matchesBlockedHash(CLEAN_TOKEN, FIXED_SALT, List.of(stored)),
                "a clean token must not be reported as a leak");
    }

    @Test
    @DisplayName("digest comparison is case-insensitive on the hex representation")
    void digestComparisonIsCaseInsensitive() {
        String stored = saltedDigest(BLOCKED_TOKEN, FIXED_SALT);
        assertTrue(LeakGuardLogic.matchesBlockedHash(BLOCKED_TOKEN, FIXED_SALT, List.of(stored.toUpperCase())),
                "uppercase hex must compare equal to lowercase hex");
    }

    // ------------------------------------------------------------------
    // Malformed blocked-hash line handling
    // ------------------------------------------------------------------

    @Test
    @DisplayName("malformed blocked-hash lines are skipped, not treated as a match")
    void malformedLinesAreSkipped() {
        List<String> lines = new ArrayList<>();
        lines.add("");
        lines.add("   ");
        lines.add("# a comment line");
        lines.add("not-a-hex-digest");
        lines.add("abc");
        lines.add(saltedDigest(BLOCKED_TOKEN, FIXED_SALT));

        List<String> parsed = LeakGuardLogic.parseBlockedHashes(lines);
        assertEquals(1, parsed.size(), "only the single well-formed 64-char hex digest must survive parsing");
        assertTrue(LeakGuardLogic.matchesBlockedHash(BLOCKED_TOKEN, FIXED_SALT, parsed),
                "the well-formed digest must still match after malformed lines are dropped");
    }

    @Test
    @DisplayName("a file of only malformed lines yields an empty blocked set and no match")
    void onlyMalformedLinesYieldsNoMatch() {
        List<String> lines = List.of("", "# comment", "zzz", "12345");
        List<String> parsed = LeakGuardLogic.parseBlockedHashes(lines);
        assertTrue(parsed.isEmpty(), "no well-formed digest should be parsed from malformed input");
        assertFalse(LeakGuardLogic.matchesBlockedHash(BLOCKED_TOKEN, FIXED_SALT, parsed),
                "an empty blocked set must never report a match");
    }

    // ------------------------------------------------------------------
    // Exit-code mapping
    // ------------------------------------------------------------------

    @Test
    @DisplayName("exit code 0 when no leak is found")
    void exitCodeZeroWhenClean() {
        assertEquals(0, LeakGuardLogic.exitCodeFor(false, false),
                "a clean scan must map to exit code 0");
    }

    @Test
    @DisplayName("exit code 1 when a leak is found")
    void exitCodeOneWhenLeakFound() {
        assertEquals(1, LeakGuardLogic.exitCodeFor(true, false),
                "a detected leak must map to a non-zero exit code");
    }

    @Test
    @DisplayName("exit code 2 when the guard itself fails to run")
    void exitCodeTwoOnGuardFailure() {
        assertEquals(2, LeakGuardLogic.exitCodeFor(false, true),
                "an internal guard failure must map to exit code 2, distinct from a detected leak");
    }

    // ------------------------------------------------------------------
    // Injected-token falsification case
    // ------------------------------------------------------------------

    @Test
    @DisplayName("falsification: an injected blocked token in a scanned line is detected")
    void injectedTokenIsDetected() {
        String stored = saltedDigest(BLOCKED_TOKEN, FIXED_SALT);
        String scannedLine = "public static final String NAME = \"" + BLOCKED_TOKEN + "\";";

        LeakGuardLogic.ScanResult result =
                LeakGuardLogic.scanLine(scannedLine, FIXED_SALT, List.of(stored));

        assertTrue(result.leaked(), "the injected blocked token must be detected in the scanned line");
        assertEquals(1, result.lineNumber(), "the reported line number must be 1 for a single-line scan");
        assertFalse(result.renderedEvidence().contains(BLOCKED_TOKEN),
                "the rendered evidence must not print the blocked value itself");
    }

    @Test
    @DisplayName("falsification: a line without the blocked token is not flagged")
    void nonInjectedLineIsNotFlagged() {
        String stored = saltedDigest(BLOCKED_TOKEN, FIXED_SALT);
        String scannedLine = "public static final String NAME = \"" + CLEAN_TOKEN + "\";";

        LeakGuardLogic.ScanResult result =
                LeakGuardLogic.scanLine(scannedLine, FIXED_SALT, List.of(stored));

        assertFalse(result.leaked(), "a line without the blocked token must not be flagged");
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static String saltedDigest(String token, String salt) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available on every JVM", e);
        }
    }
}
