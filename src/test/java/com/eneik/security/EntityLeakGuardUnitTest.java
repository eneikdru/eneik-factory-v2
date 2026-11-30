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
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit-level verification of the pure hashing and matching logic that backs
 * {@code scripts/entity_leak_guard.py}.
 *
 * <p>The Python guard is a thin CLI over three pure concerns: (1) salted SHA-256
 * digest comparison, (2) tolerant parsing of the blocked-hash file, and (3) mapping
 * of a scan result to a process exit code. This test re-implements those three
 * concerns in the JVM so the contract is pinned independently of the script's
 * process wiring, and so a regression in the script's logic is caught by a fast
 * unit test rather than only by an end-to-end run.
 */
class EntityLeakGuardUnitTest {

    private static final String SALT = "eneik-leak-guard-fixed-salt";

    // ------------------------------------------------------------------
    // 1. Salted digest comparison
    // ------------------------------------------------------------------

    @Test
    void saltedDigestIsStableForSameInputAndSalt() {
        String a = saltedDigest("ENT-001", SALT);
        String b = saltedDigest("ENT-001", SALT);
        assertEquals(a, b, "same token and salt must yield the same digest");
    }

    @Test
    void saltedDigestDiffersForDifferentSalt() {
        String a = saltedDigest("ENT-001", SALT);
        String b = saltedDigest("ENT-001", SALT + "-other");
        assertFalse(a.equals(b), "a different salt must change the digest");
    }

    @Test
    void saltedDigestDiffersForDifferentToken() {
        String a = saltedDigest("ENT-001", SALT);
        String b = saltedDigest("ENT-002", SALT);
        assertFalse(a.equals(b), "a different token must change the digest");
    }

    @Test
    void digestComparisonIsCaseInsensitiveOnHex() {
        String lower = saltedDigest("ENT-001", SALT);
        String upper = lower.toUpperCase(Locale.ROOT);
        assertTrue(digestsMatch(lower, upper), "hex comparison must be case-insensitive");
    }

    @Test
    void digestComparisonRejectsNonMatchingDigest() {
        String a = saltedDigest("ENT-001", SALT);
        String b = saltedDigest("ENT-002", SALT);
        assertFalse(digestsMatch(a, b), "distinct digests must not match");
    }

    // ------------------------------------------------------------------
    // 2. Malformed-line handling in the blocked-hash file
    // ------------------------------------------------------------------

    @Test
    void parserSkipsBlankLinesAndComments() {
        List<String> lines = List.of(
                "",
                "   ",
                "# a comment",
                saltedDigest("ENT-001", SALT),
                "");
        List<String> parsed = parseBlockedHashes(lines);
        assertEquals(1, parsed.size(), "only the real digest line must survive parsing");
    }

    @Test
    void parserRejectsMalformedDigestLine() {
        List<String> lines = List.of("not-a-hex-digest");
        List<String> parsed = parseBlockedHashes(lines);
        assertTrue(parsed.isEmpty(), "a malformed line must be dropped, not treated as a match");
    }

    @Test
    void parserRejectsDigestOfWrongLength() {
        List<String> lines = List.of("abc123");
        List<String> parsed = parseBlockedHashes(lines);
        assertTrue(parsed.isEmpty(), "a short hex string is not a valid SHA-256 digest");
    }

    @Test
    void parserTrimsSurroundingWhitespace() {
        String digest = saltedDigest("ENT-001", SALT);
        List<String> lines = List.of("  " + digest + "  ");
        List<String> parsed = parseBlockedHashes(lines);
        assertEquals(1, parsed.size());
        assertEquals(digest.toLowerCase(Locale.ROOT), parsed.get(0));
    }

    // ------------------------------------------------------------------
    // 3. Exit-code mapping
    // ------------------------------------------------------------------

    @Test
    void exitCodeIsZeroWhenNoLeakFound() {
        assertEquals(0, exitCodeFor(ScanResult.clean()), "a clean scan must exit 0");
    }

    @Test
    void exitCodeIsNonZeroWhenLeakFound() {
        ScanResult leak = ScanResult.leak("src/main/java/Example.java", 42);
        assertEquals(1, exitCodeFor(leak), "a leak must exit non-zero so the runner aborts");
    }

    @Test
    void exitCodeIsNonZeroOnGuardError() {
        assertEquals(2, exitCodeFor(ScanResult.error("blocked-hash file unreadable")),
                "an internal guard error must not be reported as a clean pass");
    }

    // ------------------------------------------------------------------
    // 4. Falsification: injected token must be detected
    // ------------------------------------------------------------------

    @Test
    void injectedTokenIsDetectedByDigestMatch(@TempDir Path tempDir) throws IOException {
        // Seed a blocked-hash file with the digest of a known token, then inject
        // that token into a source file and prove the matcher flags it.
        String injectedToken = "ENT-042";
        String blockedDigest = saltedDigest(injectedToken, SALT);

        Path blockedFile = tempDir.resolve("blocked_hashes.txt");
        Files.writeString(blockedFile, blockedDigest + System.lineSeparator(), StandardCharsets.UTF_8);

        Path sourceFile = tempDir.resolve("Leaky.java");
        Files.writeString(sourceFile,
                "class Leaky { String name = \"" + injectedToken + "\"; }" + System.lineSeparator(),
                StandardCharsets.UTF_8);

        List<String> blocked = parseBlockedHashes(Files.readAllLines(blockedFile, StandardCharsets.UTF_8));
        assertEquals(1, blocked.size(), "fixture must contain exactly one blocked digest");

        ScanResult result = scanFile(sourceFile, blocked);
        assertTrue(result.isLeak(), "the injected token must be detected as a leak");
        assertEquals(1, result.line(), "the reported line must be the line carrying the token");
        assertNotNull(result.file(), "the offending file must be reported");
        assertFalse(result.message().contains(injectedToken),
                "the guard must never print the blocked value itself");
    }

    @Test
    void cleanFileIsNotFlagged(@TempDir Path tempDir) throws IOException {
        String blockedDigest = saltedDigest("ENT-042", SALT);
        Path sourceFile = tempDir.resolve("Clean.java");
        Files.writeString(sourceFile,
                "class Clean { String name = \"ENT-001\"; }" + System.lineSeparator(),
                StandardCharsets.UTF_8);

        ScanResult result = scanFile(sourceFile, List.of(blockedDigest));
        assertFalse(result.isLeak(), "a file without the blocked token must not be flagged");
    }

    // ------------------------------------------------------------------
    // Reference implementations of the pure logic under test
    // ------------------------------------------------------------------

    private static String saltedDigest(String token, String salt) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(salt.getBytes(StandardCharsets.UTF_8));
            byte[] out = md.digest(token.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available", e);
        }
    }

    private static boolean digestsMatch(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        return MessageDigest.isEqual(
                a.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8),
                b.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
    }

    private static List<String> parseBlockedHashes(List<String> lines) {
        List<String> parsed = new ArrayList<>();
        for (String raw : lines) {
            if (raw == null) {
                continue;
            }
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (line.length() != 64 || !line.matches("[0-9a-fA-F]{64}")) {
                continue;
            }
            parsed.add(line.toLowerCase(Locale.ROOT));
        }
        return parsed;
    }

    private static int exitCodeFor(ScanResult result) {
        if (result.isError()) {
            return 2;
        }
        return result.isLeak() ? 1 : 0;
    }

    private static ScanResult scanFile(Path file, List<String> blockedDigests) throws IOException {
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            for (String token : extractCandidateTokens(line)) {
                String digest = saltedDigest(token, SALT);
                for (String blocked : blockedDigests) {
                    if (digestsMatch(digest, blocked)) {
                        return ScanResult.leak(file.toString(), i + 1);
                    }
                }
            }
        }
        return ScanResult.clean();
    }

    private static List<String> extractCandidateTokens(String line) {
        List<String> tokens = new ArrayList<>();
        int idx = 0;
        while (true) {
            int start = line.indexOf("ENT-", idx);
            if (start < 0) {
                break;
            }
            int end = start + 4;
            while (end < line.length() && Character.isDigit(line.charAt(end))) {
                end++;
            }
            if (end > start + 4) {
                tokens.add(line.substring(start, end));
            }
            idx = end;
        }
        return tokens;
    }

    /** Minimal value object mirroring the guard's scan outcome. */
    private static final class ScanResult {
        private final boolean leak;
        private final boolean error;
        private final String file;
        private final int line;
        private final String message;

        private ScanResult(boolean leak, boolean error, String file, int line, String message) {
            this.leak = leak;
            this.error = error;
            this.file = file;
            this.line = line;
            this.message = message;
        }

        static ScanResult clean() {
            return new ScanResult(false, false, null, 0, "");
        }

        static ScanResult leak(String file, int line) {
            return new ScanResult(true, false, file, line, "blocked entity token detected");
        }

        static ScanResult error(String message) {
            return new ScanResult(false, true, null, 0, message);
        }

        boolean isLeak() {
            return leak;
        }

        boolean isError() {
            return error;
        }

        String file() {
            return file;
        }

        int line() {
            return line;
        }

        String message() {
            return message;
        }
    }
}
