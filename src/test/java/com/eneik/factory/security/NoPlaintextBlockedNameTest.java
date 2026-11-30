package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Guards the suite itself: no test may depend on a plaintext blocked name
 * existing inside the repository. Fixtures are generated at runtime from a
 * fixed seed and only their SHA-256 digest is written to disk.
 */
class NoPlaintextBlockedNameTest {

    private static final List<String> FORBIDDEN_PLAINTEXT_MARKERS = List.of(
            "blocked-token-eneik-falsification-fixture-seed-v1",
            "blocked-token-eneik-audit-pr-fixture-seed-v1");

    @Test
    void testSourcesDoNotContainPlaintextBlockedNames() throws Exception {
        Path testRoot = Path.of("src", "test", "java");
        assertTrue(Files.exists(testRoot), "test source root must exist");

        try (Stream<Path> files = Files.walk(testRoot)) {
            files.filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".java"))
                    .forEach(path -> assertNoPlaintext(path));
        }
    }

    private static void assertNoPlaintext(Path path) {
        try {
            String content = Files.readString(path, StandardCharsets.UTF_8);
            for (String marker : FORBIDDEN_PLAINTEXT_MARKERS) {
                assertTrue(!content.contains(marker),
                        "test source " + path + " must not contain plaintext blocked name: " + marker);
            }
        } catch (java.io.IOException e) {
            throw new IllegalStateException("failed to read " + path, e);
        }
    }
}
