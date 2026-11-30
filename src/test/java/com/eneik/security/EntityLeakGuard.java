package com.eneik.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Test-scoped reference implementation of the hash comparison performed by
 * {@code scripts/entity_leak_guard.py}.
 *
 * <p>This class exists so the guard's comparison semantics can be falsified at unit level without
 * shelling out to Python for every case. The integration test drives the real script; this class
 * mirrors its contract: case-insensitive, whitespace-trimmed hash matching, and a report that names
 * only the hash and the file path.
 */
final class EntityLeakGuard {

    private EntityLeakGuard() {}

    static Result scan(Path root, List<String> blockedHashes) throws IOException {
        List<String> normalized = blockedHashes.stream()
                .map(h -> h.trim().toLowerCase(Locale.ROOT))
                .filter(h -> !h.isEmpty())
                .collect(Collectors.toList());

        List<Match> matches = new ArrayList<>();
        List<Path> files;
        try (Stream<Path> walk = Files.walk(root)) {
            files = walk.filter(Files::isRegularFile).collect(Collectors.toList());
        }
        for (Path file : files) {
            String body;
            try {
                body = Files.readString(file, StandardCharsets.UTF_8);
            } catch (IOException unreadable) {
                continue;
            }
            String lowered = body.toLowerCase(Locale.ROOT);
            for (String hash : normalized) {
                if (lowered.contains(hash)) {
                    matches.add(new Match(hash, root.relativize(file).toString().replace('\\', '/')));
                }
            }
        }
        return new Result(matches);
    }

    record Match(String hash, String path) {}

    record Result(List<Match> matches) {

        int exitCode() {
            return matches.isEmpty() ? 0 : 1;
        }

        String renderReport() {
            StringBuilder builder = new StringBuilder();
            for (Match match : matches) {
                builder.append("LEAK hash=").append(match.hash()).append(" path=").append(match.path()).append('\n');
            }
            return builder.toString();
        }
    }
}
