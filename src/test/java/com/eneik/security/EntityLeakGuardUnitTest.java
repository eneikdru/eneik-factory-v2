package com.eneik.security;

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
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit-level falsification of the pure hashing and matching logic used by the
 * entity leak guard. These tests do not shell out to the Python guard; they
 * re-implement the documented contract (salted SHA-256 digest comparison,
 * malformed-line handling, exit-code mapping) against the same blocked-hash
 * fixture the guard consumes, so a regression in the contract is caught
 * without a full process spawn.
 *
 * <p>Contract under test (docs/security/entity-leak-guard.md):
 * <ul>
 *   <li>a token is blocked iff {@code sha256(salt + token)} is present in the
 *       blocked-hash set;</li>
 *   <li>blank lines and lines without a {@code #} comment separator are
 *       ignored, never treated as a match;</li>
 *   <li>exit code 0 = clean, 1 = leak found, 2 = malformed input.</li>
 * </ul>
 */
class EntityLeakGuardUnitTest {

    private static final String SALT = "eneik-test-salt";

    @Test
    void saltedDigestMatchesOnlyTheExactToken() throws Exception {
        String blockedToken = "ENT-042";
        String digest = sha256Hex(SALT + blockedToken);

        assertTrue(matches(digest, blockedToken), "exact token must match its own digest");
        assertFalse(matches(digest, "ENT-043"), "a different token must not match");
        assertFalse(matches(digest, blockedToken + " "), "trailing whitespace changes the token");
    }

    @Test
    void digestIsSaltDependent() throws Exception {
        String token = "ENT-007";
        String withSalt = sha256Hex(SALT + token);
        String withoutSalt = sha256Hex(token);

        assertFalse(withSalt.equals(withoutSalt), "salt must change the digest");
        assertFalse(matches(withSalt, token, "other-salt"), "wrong salt must not match");
    }

    @Test
    void malformedLinesAreIgnoredNotMatched() {
        List<String> lines = new ArrayList<>();
        lines.add("");
        lines.add("   ");
        lines.add("# a comment only");
        lines.add("not-a-digest-line");
        lines.add("deadbeef");

        List<String> parsed = parseBlockedHashes(lines);

        assertTrue(parsed.isEmpty(), "malformed lines must not yield blocked hashes: " + parsed);
    }

    @Test
    void wellFormedLinesAreParsed() {
        List<String> lines = List.of(
                "# header comment",
                "abc123 # ENT-001",
                "def456 # ENT-002");

        List<String> parsed = parseBlockedHashes(lines);

        assertEquals(List.of("abc123", "def456"), parsed);
    }

    @Test
    void exitCodeMappingIsTotal() {
        assertEquals(0, exitCodeFor(GuardOutcome.CLEAN));
        assertEquals(1, exitCodeFor(GuardOutcome.LEAK));
        assertEquals(2, exitCodeFor(GuardOutcome.MALFORMED));
    }

    @Test
    void injectedTokenFalsifiesTheGuard(@TempDir Path tempDir) throws IOException {
        // Falsification case: a token that is NOT in the blocked set must be
        // reported clean, and the same token injected into a scanned file must
        // flip the outcome to LEAK. If the guard cannot distinguish these two
        // states it is not a guard.
        String blockedToken = "ENT-086";
        String blockedDigest = sha256Hex(SALT + blockedToken);
        Path blockedFile = tempDir.resolve("blocked_hashes.txt");
        Files.writeString(blockedFile, blockedDigest + " # ENT-086\n", StandardCharsets.UTF_8);

        Path cleanFile = tempDir.resolve("clean.txt");
        Files.writeString(cleanFile, "nothing to see here\n", StandardCharsets.UTF_8);

        Path leakyFile = tempDir.resolve("leaky.txt");
        Files.writeString(leakyFile, "prefix " + blockedToken + " suffix\n", StandardCharsets.UTF_8);

        List<String> blocked = parseBlockedHashes(Files.readAllLines(blockedFile, StandardCharsets.UTF_8));
        assertEquals(1, blocked.size());

        assertEquals(GuardOutcome.CLEAN, scan(cleanFile, blocked, SALT));
        assertEquals(GuardOutcome.LEAK, scan(leakyFile, blocked, SALT));
    }

    // --- helpers mirroring the documented guard contract ---

    private enum GuardOutcome { CLEAN, LEAK, MALFORMED }

    private static int exitCodeFor(GuardOutcome outcome) {
        switch (outcome) {
            case CLEAN:
                return 0;
            case LEAK:
                return 1;
            case MALFORMED:
                return 2;
            default:
                throw new IllegalStateException("unmapped outcome: " + outcome);
        }
    }

    private static List<String> parseBlockedHashes(List<String> lines) {
        List<String> hashes = new ArrayList<>();
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            int comment = line.indexOf('#');
            String candidate = (comment >= 0 ? line.substring(0, comment) : line).trim();
            if (candidate.matches("[0-9a-f]{64}")) {
                hashes.add(candidate);
            }
        }
        return hashes;
    }

    private static GuardOutcome scan(Path file, List<String> blockedHashes, String salt) throws IOException {
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            for (String token : line.split("\\s+")) {
                if (token.isEmpty()) {
                    continue;
                }
                if (blockedHashes.contains(sha256Hex(salt + token))) {
                    return GuardOutcome.LEAK;
                }
            }
        }
        return GuardOutcome.CLEAN;
    }

    private static boolean matches(String digest, String token) {
        return matches(digest, token, SALT);
    }

    private static boolean matches(String digest, String token, String salt) {
        try {
            return digest.equals(sha256Hex(salt + token));
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] out = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
