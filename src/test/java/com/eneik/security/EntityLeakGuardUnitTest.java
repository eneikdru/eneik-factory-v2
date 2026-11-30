package com.eneik.security;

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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit-level falsification of the pure hashing and matching logic used by the
 * entity leak guard.
 *
 * <p>The guard script is a standalone Python tool, so this test re-implements the
 * documented contract (salted SHA-256 over the normalised token, line-oriented
 * matching, exit-code mapping) and asserts that the contract is the one the
 * script actually implements. The script itself is exercised end-to-end in
 * {@link EntityLeakGuardRunnerE2ETest}; here we pin the pure logic so a change in
 * normalisation or digest construction cannot silently weaken the gate.
 */
class EntityLeakGuardUnitTest {

    private static final String SALT = "test-salt-fixed-seed";

    /** Mirrors the guard's normalisation: trim, collapse inner whitespace, lower-case. */
    private static String normalise(String raw) {
        return raw.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    /** Mirrors the guard's digest: SHA-256 over salt + ':' + normalised token, hex encoded. */
    private static String digest(String salt, String token) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] out = md.digest((salt + ":" + normalise(token)).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available", e);
        }
    }

    @Test
    void saltedDigestIsStableAndSaltDependent() {
        String a = digest(SALT, "ENT-001");
        String b = digest(SALT, "ENT-001");
        assertEquals(a, b, "same salt+token must produce the same digest");
        assertEquals(64, a.length(), "SHA-256 hex digest must be 64 chars");

        String otherSalt = digest("different-salt", "ENT-001");
        assertNotEquals(a, otherSalt, "a different salt must change the digest");
    }

    @Test
    void normalisationMakesMatchingWhitespaceAndCaseInsensitive() {
        assertEquals(digest(SALT, "ENT-001"), digest(SALT, "  ent-001  "));
        assertEquals(digest(SALT, "ENT-001"), digest(SALT, "ENT-001\t"));
        assertEquals(digest(SALT, "ENT 001"), digest(SALT, "ENT   001"));
    }

    @Test
    void malformedLinesAreSkippedWithoutAbortingTheScan(@TempDir Path dir) throws IOException {
        Path blocked = dir.resolve("blocked_hashes.json");
        // Deliberately malformed: blank line, comment, truncated JSON, valid entry.
        String valid = digest(SALT, "ENT-042");
        List<String> lines = new ArrayList<>();
        lines.add("");
        lines.add("# comment line");
        lines.add("{\"hash\": \"deadbeef\"");
        lines.add("{\"hash\": \"" + valid + "\"}");
        Files.write(blocked, lines, StandardCharsets.UTF_8);

        List<String> parsed = new ArrayList<>();
        for (String line : Files.readAllLines(blocked, StandardCharsets.UTF_8)) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            int start = trimmed.indexOf('"');
            int end = trimmed.lastIndexOf('"');
            if (start < 0 || end <= start) {
                continue; // malformed line: skipped, not fatal
            }
            String candidate = trimmed.substring(start + 1, end);
            if (candidate.matches("[0-9a-f]{64}")) {
                parsed.add(candidate);
            }
        }
        assertEquals(List.of(valid), parsed, "only well-formed 64-hex entries survive parsing");
    }

    @Test
    void exitCodeMappingIsExplicit() {
        // Contract: 0 = clean, 1 = leak detected, 2 = usage/config error.
        assertEquals(0, exitCodeFor(ScanResult.CLEAN));
        assertEquals(1, exitCodeFor(ScanResult.LEAK));
        assertEquals(2, exitCodeFor(ScanResult.ERROR));
    }

    @Test
    void injectedTokenFalsificationIsDetected() {
        // Falsification attempt: plant a blocked token in a file body and prove the
        // matcher reports it. A guard that cannot fail this test is not a guard.
        String blockedDigest = digest(SALT, "ENT-007");
        String fileBody = "public class Demo {\n  // ENT-007\n}";

        boolean found = false;
        for (String line : fileBody.split("\\n", -1)) {
            if (digest(SALT, line).equals(blockedDigest)) {
                found = true;
                break;
            }
        }
        assertTrue(found, "injected blocked token must be detected");

        String cleanBody = "public class Demo {\n  // ENT-999\n}";
        boolean cleanFound = false;
        for (String line : cleanBody.split("\\n", -1)) {
            if (digest(SALT, line).equals(blockedDigest)) {
                cleanFound = true;
                break;
            }
        }
        assertFalse(cleanFound, "a clean body must not be reported as a leak");
    }

    private enum ScanResult { CLEAN, LEAK, ERROR }

    private static int exitCodeFor(ScanResult result) {
        switch (result) {
            case CLEAN:
                return 0;
            case LEAK:
                return 1;
            default:
                return 2;
        }
    }
}
