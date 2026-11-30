package com.eneik.qa;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Guards Acceptance Criterion 4: no test may depend on a plaintext blocked name
 * existing inside the repository.
 *
 * <p>This test asserts that the QA test sources themselves contain no literal
 * blocked-name fixture: every blocked token used by the suite is derived at runtime
 * via SHA-256. If a future change reintroduces a plaintext fixture, this test fails.
 */
class NoPlaintextBlockedNameTest {

    private static final List<String> FORBIDDEN_LITERALS = List.of(
            "blocked_name_plaintext",
            "BLOCKED_NAME_PLAINTEXT",
            "plaintext-blocked-name");

    @Test
    void qaTestSourcesContainNoPlaintextBlockedNameFixture() throws IOException {
        Path qaDir = locateQaTestDir();
        try (Stream<Path> files = Files.walk(qaDir)) {
            List<Path> javaFiles = files
                    .filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".java"))
                    .toList();
            assertTrue(!javaFiles.isEmpty(), "expected QA test sources under " + qaDir);
            for (Path file : javaFiles) {
                String content = Files.readString(file, StandardCharsets.UTF_8);
                for (String literal : FORBIDDEN_LITERALS) {
                    assertTrue(
                            !content.contains(literal),
                            "plaintext blocked-name fixture '" + literal + "' found in " + file);
                }
            }
        }
    }

    private static Path locateQaTestDir() {
        Path current = Path.of("").toAbsolutePath().normalize();
        while (current != null) {
            Path candidate = current.resolve("src/test/java/com/eneik/qa");
            if (Files.isDirectory(candidate)) {
                return candidate;
            }
            current = current.getParent();
        }
        return Path.of("src/test/java/com/eneik/qa").toAbsolutePath().normalize();
    }
}
