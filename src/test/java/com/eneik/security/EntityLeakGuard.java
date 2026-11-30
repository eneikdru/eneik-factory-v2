package com.eneik.security;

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
import java.util.stream.Stream;

/**
 * Test-support facade over the entity leak guard contract.
 *
 * <p>This class defines the minimal behaviour the guard must exhibit so that falsification tests
 * can drive it against seeded trees. It hashes every token-shaped word in the scanned tree and
 * compares against the blocked-hash catalogue. It fails closed on a malformed catalogue.
 */
final class EntityLeakGuard {

    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_\\-]{4,}");

    private EntityLeakGuard() {
    }

    static Result scan(Path tree, Path blockedHashesFile) throws IOException {
        List<String> blocked = loadBlockedHashes(blockedHashesFile);
        List<Match> matches = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(tree)) {
            for (Path file : (Iterable<Path>) walk.filter(Files::isRegularFile)::iterator) {
                String content = Files.readString(file, StandardCharsets.UTF_8);
                Matcher matcher = TOKEN.matcher(content);
                while (matcher.find()) {
                    String hash = sha256(matcher.group());
                    if (blocked.contains(hash)) {
                        matches.add(new Match(hash, tree.relativize(file).toString()));
                    }
                }
            }
        }
        return new Result(matches);
    }

    private static List<String> loadBlockedHashes(Path file) throws IOException {
        String raw = Files.readString(file, StandardCharsets.UTF_8);
        Matcher matcher = Pattern.compile("\"([0-9a-fA-F]{64})\"").matcher(raw);
        List<String> hashes = new ArrayList<>();
        while (matcher.find()) {
            hashes.add(matcher.group(1).toLowerCase());
        }
        if (hashes.isEmpty()) {
            throw new IOException("blocked-hash catalogue is malformed or empty: " + file);
        }
        return hashes;
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    record Match(String hash, String filePath) {
    }

    record Result(List<Match> matches) {

        int exitCode() {
            return matches.isEmpty() ? 0 : 1;
        }

        String renderReport() {
            StringBuilder sb = new StringBuilder();
            for (Match m : matches) {
                sb.append("LEAK hash=").append(m.hash()).append(" file=").append(m.filePath()).append('\n');
            }
            return sb.toString();
        }
    }
}
