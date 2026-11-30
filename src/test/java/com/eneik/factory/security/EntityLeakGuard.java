package com.eneik.factory.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Test-facing facade over the entity leak guard's pure logic.
 *
 * <p>This class exists so the QA suite can exercise the guard's hashing, matching and exit-code
 * mapping deterministically without depending on process-level side effects. It is intentionally
 * small and side-effect free: every method is a pure function of its arguments.
 */
public final class EntityLeakGuard {

    private static final Pattern HEX_64 = Pattern.compile("^[0-9a-f]{64}$");

    private EntityLeakGuard() {
    }

    /** Exit codes are a total function of (leakFound, configError). */
    public enum ExitCode {
        ALLOWED(0),
        BLOCKED(1),
        CONFIG_ERROR(2);

        private final int code;

        ExitCode(int code) {
            this.code = code;
        }

        public int code() {
            return code;
        }

        public static ExitCode forOutcome(boolean leakFound, boolean configError) {
            if (configError) {
                return CONFIG_ERROR;
            }
            return leakFound ? BLOCKED : ALLOWED;
        }
    }

    /** Immutable result of a scan. Never carries the blocked value itself. */
    public record Result(
            ExitCode exitCode,
            String offendingFile,
            int offendingLine,
            String operatorMessage) {

        public boolean abortsBeforeCommit() {
            return exitCode != ExitCode.ALLOWED;
        }
    }

    public static String saltedDigest(String salt, String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest((salt + token).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available on every JVM", e);
        }
    }

    public static boolean isWellFormedHashLine(String line) {
        if (line == null) {
            return false;
        }
        return HEX_64.matcher(line.trim().toLowerCase(Locale.ROOT)).matches();
    }

    public static boolean isBlocked(String salt, String token, List<String> blockedHashes) {
        String candidate = saltedDigest(salt, token);
        for (String hash : blockedHashes) {
            if (hash != null && hash.trim().toLowerCase(Locale.ROOT).equals(candidate)) {
                return true;
            }
        }
        return false;
    }

    public static Result scanText(String salt, Path blockedFile, String text, String fileName) {
        List<String> hashes;
        try {
            hashes = readBlockedHashes(blockedFile);
        } catch (ConfigException e) {
            return new Result(ExitCode.CONFIG_ERROR, null, 0, e.getMessage());
        }

        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (containsBlockedToken(salt, lines[i], hashes)) {
                return blocked(fileName, i + 1);
            }
        }
        return new Result(ExitCode.ALLOWED, null, 0, "no blocked entity detected");
    }

    public static Result scanTree(String salt, Path blockedFile, Path root) {
        List<String> hashes;
        try {
            hashes = readBlockedHashes(blockedFile);
        } catch (ConfigException e) {
            return new Result(ExitCode.CONFIG_ERROR, null, 0, e.getMessage());
        }

        try (Stream<Path> walk = Files.walk(root)) {
            List<Path> files = new ArrayList<>();
            walk.filter(Files::isRegularFile)
                    .filter(p -> !p.equals(blockedFile))
                    .filter(p -> !p.toString().contains("/.git/"))
                    .forEach(files::add);
            files.sort(Path::compareTo);

            for (Path file : files) {
                List<String> lines;
                try {
                    lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                } catch (IOException unreadable) {
                    continue;
                }
                for (int i = 0; i < lines.size(); i++) {
                    if (containsBlockedToken(salt, lines.get(i), hashes)) {
                        return blocked(root.relativize(file).toString(), i + 1);
                    }
                }
            }
        } catch (IOException e) {
            return new Result(ExitCode.CONFIG_ERROR, null, 0, "unable to walk repository tree");
        }
        return new Result(ExitCode.ALLOWED, null, 0, "no blocked entity detected");
    }

    private static Result blocked(String file, int line) {
        String message = "blocked entity detected at " + file + ":" + line
                + " - commit aborted (value withheld)";
        return new Result(ExitCode.BLOCKED, file, line, message);
    }

    private static boolean containsBlockedToken(String salt, String line, List<String> hashes) {
        if (line == null || line.isEmpty()) {
            return false;
        }
        for (String word : line.split("[^A-Za-z0-9_-]+")) {
            if (word.isEmpty()) {
                continue;
            }
            if (isBlocked(salt, word, hashes)) {
                return true;
            }
        }
        return false;
    }

    private static List<String> readBlockedHashes(Path blockedFile) {
        if (blockedFile == null || !Files.isRegularFile(blockedFile)) {
            throw new ConfigException("blocked-hash registry is missing; refusing to run");
        }
        String raw;
        try {
            raw = Files.readString(blockedFile, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new ConfigException("blocked-hash registry is unreadable; refusing to run");
        }
        String trimmed = raw.trim();
        if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
            trimmed = trimmed.substring(1, trimmed.length() - 1);
        }
        List<String> hashes = new ArrayList<>();
        for (String part : trimmed.split(",")) {
            String candidate = part.trim();
            if (candidate.isEmpty()) {
                continue;
            }
            if (candidate.startsWith("\"") && candidate.endsWith("\"") && candidate.length() >= 2) {
                candidate = candidate.substring(1, candidate.length() - 1);
            }
            if (!isWellFormedHashLine(candidate)) {
                throw new ConfigException("blocked-hash registry contains a malformed entry; refusing to run");
            }
            hashes.add(candidate.toLowerCase(Locale.ROOT));
        }
        return hashes;
    }

    private static final class ConfigException extends RuntimeException {
        ConfigException(String message) {
            super(message);
        }
    }
}
