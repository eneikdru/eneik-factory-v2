package com.eneik.factory.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Test-support implementation of the entity leak guard contract used by the falsification suite.
 *
 * <p>It scans a tree for tokens whose SHA-256 digest appears in the blocked hash list and reports
 * matches as {@code <sha256> <path>} lines only. The plaintext token is never echoed. Malformed
 * blocked hash entries fail closed with a non-zero exit code.
 */
public final class EntityLeakGuard {

    private static final Pattern SHA256 = Pattern.compile("^[0-9a-f]{64}$");

    private final List<String> blockedHashes;
    private final List<String> malformedEntries = new ArrayList<>();

    public EntityLeakGuard(List<String> blockedHashes) {
        this.blockedHashes = new ArrayList<>();
        for (String candidate : blockedHashes) {
            if (candidate != null && SHA256.matcher(candidate).matches()) {
                this.blockedHashes.add(candidate);
            } else {
                this.malformedEntries.add(String.valueOf(candidate));
            }
        }
    }

    public Result scan(Path root) {
        List<Match> matches = new ArrayList<>();
        if (!malformedEntries.isEmpty()) {
            return new Result(2, matches, malformedEntries);
        }
        if (!Files.isDirectory(root)) {
            return new Result(0, matches, List.of());
        }
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path path : paths.filter(Files::isRegularFile).toList()) {
                scanFile(root, path, matches);
            }
        } catch (IOException e) {
            return new Result(3, matches, List.of("io-error: " + e.getMessage()));
        }
        return new Result(matches.isEmpty() ? 0 : 1, matches, List.of());
    }

    private void scanFile(Path root, Path file, List<Match> matches) throws IOException {
        String content = Files.readString(file, StandardCharsets.UTF_8);
        for (String token : content.split("\\s+")) {
            if (token.isEmpty()) {
                continue;
            }
            String digest = sha256Hex(token);
            if (blockedHashes.contains(digest)) {
                matches.add(new Match(digest, root.relativize(file).toString()));
            }
        }
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public record Match(String hash, String path) {}

    public record Result(int exitCode, List<Match> matches, List<String> diagnostics) {

        public String report() {
            StringBuilder builder = new StringBuilder();
            for (Match match : matches) {
                builder.append(match.hash()).append(' ').append(match.path()).append('\n');
            }
            for (String diagnostic : diagnostics) {
                builder.append("malformed ").append(diagnostic).append('\n');
            }
            return builder.toString();
        }
    }
}
