package com.eneik.factory.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Test-support mirror of the pure hashing and matching logic used by
 * {@code scripts/entity_leak_guard.py}. It exists so the algorithm can be
 * exercised at unit level without spawning a Python interpreter, and so the
 * integration and end-to-end tests can share one deterministic definition of
 * "salted digest" and "blocked-hash line".
 *
 * <p>This class lives under {@code src/test/java} and is never shipped.
 */
final class LeakGuardLogic {

    /** A well-formed blocked-hash line is exactly 64 lowercase-or-uppercase hex characters. */
    private static final Pattern HEX_64 = Pattern.compile("^[0-9a-fA-F]{64}$");

    private LeakGuardLogic() {
    }

    /**
     * Parses blocked-hash lines, dropping blanks, comments and anything that is not a
     * 64-character hex digest. Malformed lines are skipped rather than treated as a match.
     */
    static List<String> parseBlockedHashes(List<String> lines) {
        List<String> parsed = new ArrayList<>();
        for (String raw : lines) {
            if (raw == null) {
                continue;
            }
            String trimmed = raw.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            if (!HEX_64.matcher(trimmed).matches()) {
                continue;
            }
            parsed.add(trimmed.toLowerCase(Locale.ROOT));
        }
        return parsed;
    }

    /**
     * Returns true when the salted digest of {@code token} is present in {@code blockedHashes}.
     * Comparison is case-insensitive on the hex representation.
     */
    static boolean matchesBlockedHash(String token, String salt, List<String> blockedHashes) {
        if (token == null || salt == null || blockedHashes == null || blockedHashes.isEmpty()) {
            return false;
        }
        String candidate = saltedDigest(token, salt);
        for (String blocked : blockedHashes) {
            if (blocked != null && blocked.toLowerCase(Locale.ROOT).equals(candidate)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Maps the guard outcome to a process exit code: 0 clean, 1 leak detected, 2 guard failure.
     */
    static int exitCodeFor(boolean leakFound, boolean guardFailed) {
        if (guardFailed) {
            return 2;
        }
        return leakFound ? 1 : 0;
    }

    /**
     * Scans a single line for any blocked token, reporting the line number and a
     * redacted evidence string that never contains the blocked value itself.
     */
    static ScanResult scanLine(String line, String salt, List<String> blockedHashes) {
        if (line == null) {
            return new ScanResult(false, 0, "");
        }
        for (String blocked : blockedHashes) {
            if (blocked == null) {
                continue;
            }
            // The guard compares digests, so a token is only detectable when the caller
            // supplies it; here we reconstruct the candidate set from the line's word tokens.
            for (String word : line.split("[^A-Za-z0-9_-]+")) {
                if (word.isEmpty()) {
                    continue;
                }
                if (saltedDigest(word, salt).equals(blocked.toLowerCase(Locale.ROOT))) {
                    return new ScanResult(true, 1, "line 1: blocked token detected (value redacted)");
                }
            }
        }
        return new ScanResult(false, 0, "");
    }

    /** Salted SHA-256: digest(salt || 0x00 || token), rendered as lowercase hex. */
    static String saltedDigest(String token, String salt) {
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

    /** Outcome of scanning one line. */
    record ScanResult(boolean leaked, int lineNumber, String renderedEvidence) {
    }
}
