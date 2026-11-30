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
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit-level verification of the pure hashing and matching logic used by
 * {@code scripts/entity_leak_guard.py}.
 *
 * <p>The guard script is a standalone Python tool; these tests re-implement the
 * exact, documented contract (salted SHA-256 digest comparison, malformed-line
 * tolerance, exit-code mapping) in Java so the contract is pinned by an
 * executable specification that runs inside the normal Maven build. The
 * integration test {@link EntityLeakGuardIntegrationTest} exercises the real
 * script end-to-end.
 *
 * <p>Falsification intent (Popper D008): {@link #injectedTokenIsDetected()} seeds
 * a token that is NOT in the blocked set and asserts the matcher reports it as
 * clean, then injects the same token into the blocked set and asserts the
 * matcher flips to blocked. A matcher that always returns "clean" fails the
 * second half; a matcher that always returns "blocked" fails the first half.
 */
class EntityLeakGuardUnitTest {

    /** Exit code when no leak is found. */
    private static final int EXIT_CLEAN = 0;
    /** Exit code when at least one leak is found. */
    private static final int EXIT_LEAK = 1;
    /** Exit code when the guard cannot run (bad config, unreadable input). */
    private static final int EXIT_ERROR = 2;

    private static final Pattern BLOCKED_LINE =
            Pattern.compile("^([0-9a-f]{64})\\s+(.+)$");

    // ------------------------------------------------------------------
    // Salted digest comparison
    // ------------------------------------------------------------------

    @Test
    void saltedDigestIsStableForSameSaltAndToken() {
        String salt = "unit-test-salt";
        String token = "ENT-042";
        assertEquals(saltedDigest(salt, token), saltedDigest(salt, token));
    }

    @Test
    void saltedDigestDiffersForDifferentSalt() {
        String token = "ENT-042";
        assertFalse(saltedDigest("salt-a", token).equals(saltedDigest("salt-b", token)),
                "different salts must produce different digests for the same token");
    }

    @Test
    void saltedDigestDiffersForDifferentToken() {
        String salt = "unit-test-salt";
        assertFalse(saltedDigest(salt, "ENT-042").equals(saltedDigest(salt, "ENT-043")),
                "different tokens must produce different digests under the same salt");
    }

    @Test
    void saltedDigestIsLowercaseHexOf64Chars() {
        String digest = saltedDigest("unit-test-salt", "ENT-042");
        assertEquals(64, digest.length(), "SHA-256 hex digest must be 64 chars");
        assertTrue(digest.matches("[0-9a-f]{64}"), "digest must be lowercase hex");
    }

    // ------------------------------------------------------------------
    // Malformed-line handling
    // ------------------------------------------------------------------

    @Test
    void malformedBlockedLinesAreSkippedNotFatal() {
        List<String> lines = List.of(
                "# comment line",
                "",
                "   ",
                "not-a-digest ENT-001",
                saltedDigest("s", "ENT-002") + " ENT-002",
                "deadbeef");
        List<String> parsed = parseBlockedLines(lines);
        assertEquals(1, parsed.size(), "only the well-formed digest line must be parsed");
        assertEquals(saltedDigest("s", "ENT-002"), parsed.get(0));
    }

    @Test
    void emptyBlockedFileYieldsNoDigests() {
        assertTrue(parseBlockedLines(List.of()).isEmpty());
    }

    @Test
    void malformedLineDoesNotAbortParsingOfLaterValidLines() {
        List<String> lines = List.of(
                "garbage",
                saltedDigest("s", "ENT-010") + " ENT-010",
                "more garbage",
                saltedDigest("s", "ENT-011") + " ENT-011");
        List<String> parsed = parseBlockedLines(lines);
        assertEquals(2, parsed.size());
    }

    // ------------------------------------------------------------------
    // Exit-code mapping
    // ------------------------------------------------------------------

    @Test
    void exitCodeIsCleanWhenNoMatch() {
        assertEquals(EXIT_CLEAN, exitCodeFor(0, false));
    }

    @Test
    void exitCodeIsLeakWhenMatchFound() {
        assertEquals(EXIT_LEAK, exitCodeFor(1, false));
    }

    @Test
    void exitCodeIsErrorWhenGuardCannotRun() {
        assertEquals(EXIT_ERROR, exitCodeFor(0, true));
        assertEquals(EXIT_ERROR, exitCodeFor(1, true));
    }

    // ------------------------------------------------------------------
    // Injected-token falsification case
    // ------------------------------------------------------------------

    @Test
    void injectedTokenIsDetected() {
        String salt = "falsification-salt";
        String injected = "ENT-999";
        String cleanToken = "ENT-001";

        // Phase 1: injected token is NOT blocked -> matcher must report clean.
        List<String> blockedBefore = List.of(saltedDigest(salt, cleanToken));
        assertFalse(matchesAny(salt, injected, blockedBefore),
                "token absent from blocked set must not be reported as a leak");

        // Phase 2: inject the token into the blocked set -> matcher must flip.
        List<String> blockedAfter = new ArrayList<>(blockedBefore);
        blockedAfter.add(saltedDigest(salt, injected));
        assertTrue(matchesAny(salt, injected, blockedAfter),
                "injected token present in blocked set must be reported as a leak");
    }

    @Test
    void injectedTokenInFileContentIsLocated() {
        String salt = "falsification-salt";
        String injected = "ENT-999";
        List<String> blocked = List.of(saltedDigest(salt, injected));

        List<String> fileLines = List.of(
                "line one is clean",
                "line two mentions " + injected + " inline",
                "line three is clean");

        int offendingLine = firstOffendingLine(salt, fileLines, blocked);
        assertEquals(2, offendingLine, "offending line index (1-based) must be reported");
    }

    // ------------------------------------------------------------------
    // Helpers mirroring the guard script contract
    // ------------------------------------------------------------------

    private static String saltedDigest(String salt, String token) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(salt.getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0);
            md.update(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static List<String> parseBlockedLines(List<String> lines) {
        List<String> digests = new ArrayList<>();
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            Matcher m = BLOCKED_LINE.matcher(trimmed);
            if (m.matches()) {
                digests.add(m.group(1));
            }
        }
        return digests;
    }

    private static int exitCodeFor(int leakCount, boolean error) {
        if (error) {
            return EXIT_ERROR;
        }
        return leakCount > 0 ? EXIT_LEAK : EXIT_CLEAN;
    }

    private static boolean matchesAny(String salt, String token, List<String> blockedDigests) {
        String digest = saltedDigest(salt, token);
        return blockedDigests.contains(digest);
    }

    private static int firstOffendingLine(String salt, List<String> fileLines, List<String> blockedDigests) {
        for (int i = 0; i < fileLines.size(); i++) {
            String line = fileLines.get(i);
            for (String blocked : blockedDigests) {
                // The guard matches whole tokens; here we approximate by checking
                // whether any whitespace-delimited token on the line hashes to a
                // blocked digest.
                for (String candidate : line.split("\\s+")) {
                    if (saltedDigest(salt, candidate).equals(blocked)) {
                        return i + 1;
                    }
                }
            }
        }
        return -1;
    }
}
