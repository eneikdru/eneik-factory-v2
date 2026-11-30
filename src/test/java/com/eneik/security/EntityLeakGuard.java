package com.eneik.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Test-support facade over the production leak-guard logic.
 *
 * <p>Kept in the test source set so the falsification suite can drive the guard
 * against seeded fixture trees without touching production code. The production
 * entry point remains {@code scripts/entity_leak_guard.py}; the integration test
 * exercises that script directly.
 */
final class EntityLeakGuard {

    private EntityLeakGuard() {
    }

    static EntityLeakGuardResult scan(Path root, List<String> blockedHashes) throws IOException {
        List<EntityLeakGuardMatch> matches = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root, 32)) {
            List<Path> files = walk.filter(Files::isRegularFile).toList();
            for (Path file : files) {
                String content;
                try {
                    content = Files.readString(file, StandardCharsets.UTF_8);
                } catch (IOException e) {
                    continue;
                }
                String normalised = content.toLowerCase(Locale.ROOT);
                for (String hash : blockedHashes) {
                    if (normalised.contains(hash.toLowerCase(Locale.ROOT))) {
                        matches.add(new EntityLeakGuardMatch(hash, root.relativize(file).toString()));
                    }
                }
            }
        }
        return new EntityLeakGuardResult(matches.isEmpty() ? 0 : 1, matches);
    }

    static boolean hashesEqual(String left, String right) {
        if (left == null || right == null) {
            return false;
        }
        return left.toLowerCase(Locale.ROOT).equals(right.toLowerCase(Locale.ROOT));
    }
}
