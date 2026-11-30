package com.eneik.factory.guard;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Pure, deterministic leak-guard logic.
 *
 * <p>Compares salted SHA-256 digests of candidate tokens against a registry of
 * blocked entity digests. No real entity name is ever stored or logged here:
 * the registry holds only salted digests, and findings reference the offending
 * file and line number, never the matched value.
 *
 * <p>This class is intentionally free of I/O so that it can be unit-tested
 * exhaustively (BARCAN-TAG-06, Popper D008: actively try to falsify).
 */
public final class EntityLeakGuard {

    /** Exit code when the scan is clean. */
    public static final int EXIT_CLEAN = 0;

    /** Exit code when at least one blocked token was found. */
    public static final int EXIT_LEAK = 1;

    /** Exit code when the guard could not run (bad input, unreadable registry). */
    public static final int EXIT_ERROR = 2;

    private final String salt;
    private final List<String> blockedDigests;

    public EntityLeakGuard(String salt, List<String> blockedDigests) {
        this.salt = Objects.requireNonNull(salt, "salt");
        this.blockedDigests = List.copyOf(Objects.requireNonNull(blockedDigests, "blockedDigests"));
    }

    /**
     * Computes the salted SHA-256 digest of a token, lower-case hex.
     *
     * @param token raw token; must not be null
     * @return 64-character lower-case hex digest
     */
    public String digest(String token) {
        Objects.requireNonNull(token, "token");
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(salt.getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0x1f);
            md.update(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /**
     * Returns true when the given token matches a blocked digest.
     * Comparison is constant-time-ish over the digest set and case-insensitive
     * on the hex representation so that a registry written in upper case still
     * matches.
     */
    public boolean isBlocked(String token) {
        if (token == null || token.isEmpty()) {
            return false;
        }
        String candidate = digest(token);
        for (String blocked : blockedDigests) {
            if (blocked != null && blocked.toLowerCase(Locale.ROOT).equals(candidate)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Scans a single line of text for any blocked token.
     *
     * <p>Tokenisation is deliberately conservative: the whole trimmed line is
     * checked first, then whitespace/punctuation-separated words. This catches
     * both a bare entity name on its own line and an entity name embedded in a
     * sentence.
     *
     * @param line raw line, may be null
     * @return true when the line contains a blocked token
     */
    public boolean lineContainsLeak(String line) {
        if (line == null) {
            return false;
        }
        String trimmed = line.strip();
        if (trimmed.isEmpty()) {
            return false;
        }
        if (isBlocked(trimmed)) {
            return true;
        }
        for (String word : trimmed.split("[^\\p{L}\\p{N}_-]+")) {
            if (!word.isEmpty() && isBlocked(word)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Scans a whole document, returning findings that reference only the file
     * path and 1-based line number. The matched value is never included.
     *
     * @param path file path used in the finding
     * @param content full file content
     * @return list of findings, empty when clean
     */
    public List<LeakFinding> scan(String path, String content) {
        List<LeakFinding> findings = new ArrayList<>();
        if (content == null) {
            return findings;
        }
        String[] lines = content.split("\\R", -1);
        for (int i = 0; i < lines.length; i++) {
            if (lineContainsLeak(lines[i])) {
                findings.add(new LeakFinding(path, i + 1));
            }
        }
        return findings;
    }

    /**
     * Maps a scan result to the process exit code contract.
     *
     * @param findings findings from {@link #scan(String, String)}
     * @return {@link #EXIT_CLEAN} when empty, {@link #EXIT_LEAK} otherwise
     */
    public static int exitCodeFor(List<LeakFinding> findings) {
        if (findings == null) {
            return EXIT_ERROR;
        }
        return findings.isEmpty() ? EXIT_CLEAN : EXIT_LEAK;
    }

    /** A finding references only location, never the blocked value. */
    public record LeakFinding(String path, int line) {
        public LeakFinding {
            Objects.requireNonNull(path, "path");
            if (line < 1) {
                throw new IllegalArgumentException("line must be >= 1");
            }
        }

        @Override
        public String toString() {
            return path + ":" + line;
        }
    }
}
