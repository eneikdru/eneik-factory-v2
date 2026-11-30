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

/**
 * Test-scope reference implementation of the entity leak guard hash comparison.
 *
 * <p>This mirrors the semantics of {@code scripts/entity_leak_guard.py} so that the hash
 * comparison and the report rendering can be falsified at unit level without shelling out to
 * Python. The report names only the offending hash and the file path, never the plaintext token.
 */
final class EntityLeakGuard {

    private EntityLeakGuard() {}

    static Report scan(List<Path> files, List<String> blockedHashes) throws IOException {
        List<Match> matches = new ArrayList<>();
        for (Path file : files) {
            String content = Files.readString(file, StandardCharsets.UTF_8);
            for (String token : tokenize(content)) {
                String hash = sha256Hex(token);
                if (blockedHashes.contains(hash)) {
                    matches.add(new Match(hash, file));
                }
            }
        }
        return new Report(matches);
    }

    private static List<String> tokenize(String content) {
        List<String> tokens = new ArrayList<>();
        for (String raw : content.split("\\s+")) {
            String trimmed = raw.strip();
            if (!trimmed.isEmpty()) {
                tokens.add(trimmed);
            }
        }
        return tokens;
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available", e);
        }
    }

    record Match(String hash, Path file) {}

    static final class Report {

        private final List<Match> matches;

        Report(List<Match> matches) {
            this.matches = List.copyOf(matches);
        }

        int matchCount() {
            return matches.size();
        }

        boolean isClean() {
            return matches.isEmpty();
        }

        String render() {
            StringBuilder sb = new StringBuilder();
            for (Match match : matches) {
                sb.append("LEAK hash=")
                        .append(match.hash())
                        .append(" file=")
                        .append(match.file())
                        .append('\n');
            }
            return sb.toString();
        }
    }
}
