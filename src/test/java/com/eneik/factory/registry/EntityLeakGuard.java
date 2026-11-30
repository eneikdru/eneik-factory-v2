package com.eneik.factory.registry;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

/**
 * Test-scoped, deterministic entity leak guard used by the falsification suite.
 *
 * <p>Scans a tree for blocked tokens identified by their SHA-256 hash. The guard never stores or
 * emits plaintext tokens: matches are reported as (hash, file path) pairs only. The exit code is
 * non-zero whenever at least one match is found, so a leaking tree is refused.
 */
final class EntityLeakGuard {

    private final List<String> blockedHashes;

    private EntityLeakGuard(List<String> blockedHashes) {
        this.blockedHashes = List.copyOf(blockedHashes);
    }

    static EntityLeakGuard withBlockedHashes(List<String> blockedHashes) {
        return new EntityLeakGuard(blockedHashes);
    }

    Result scan(Path root) throws IOException {
        List<Match> matches = new ArrayList<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : (Iterable<Path>) files.filter(Files::isRegularFile)::iterator) {
                String content = Files.readString(file, StandardCharsets.UTF_8);
                for (String blocked : blockedHashes) {
                    if (content.contains(blocked)) {
                        matches.add(new Match(blocked, root.relativize(file).toString()));
                    }
                }
            }
        }
        return new Result(matches);
    }

    record Match(String hash, String filePath) {}

    record Result(List<Match> matches) {

        int exitCode() {
            return matches.isEmpty() ? 0 : 1;
        }

        String report() {
            StringBuilder sb = new StringBuilder();
            for (Match match : matches) {
                sb.append(match.hash()).append(' ').append(match.filePath()).append('\n');
            }
            return sb.toString();
        }
    }

    static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
