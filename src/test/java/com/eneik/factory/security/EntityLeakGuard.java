package com.eneik.factory.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Test-scoped, dependency-free reimplementation of the hash-comparison contract
 * exercised by scripts/entity_leak_guard.py.
 *
 * <p>This class exists so the falsification tests can drive the guard's hash
 * comparison logic in-process without shelling out to Python. It mirrors the
 * production contract: a file is flagged when any whitespace-delimited token in
 * it hashes (SHA-256, lowercase hex) to a blocked hash. Reports name only the
 * hash and the file path, never the plaintext token.</p>
 */
final class EntityLeakGuard {

    private final Set<String> blockedHashes;

    EntityLeakGuard(List<String> blockedHashes) {
        this.blockedHashes = Set.copyOf(blockedHashes);
    }

    Result scan(Path root) throws IOException {
        List<Match> matches = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path path : paths.filter(Files::isRegularFile).toList()) {
                String content = Files.readString(path, StandardCharsets.UTF_8);
                for (String token : content.split("\\s+")) {
                    if (token.isEmpty()) {
                        continue;
                    }
                    String hash = sha256Hex(token);
                    if (blockedHashes.contains(hash)) {
                        matches.add(new Match(hash, path.toString()));
                    }
                }
            }
        }
        return new Result(matches.isEmpty() ? 0 : 1, matches);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    record Match(String hash, String path) {
        @Override
        public String toString() {
            return "match hash=" + hash + " path=" + path;
        }
    }

    record Result(int exitCode, List<Match> matches) {
    }
}
