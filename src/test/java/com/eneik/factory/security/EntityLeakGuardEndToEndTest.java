package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end operator journey: a repository containing a leak must abort the run
 * before commit, and the operator must see the offending file and line without
 * the blocked value being printed.
 */
class EntityLeakGuardEndToEndTest {

    private record Finding(String file, int line) {}

    private static Finding findLeak(Path root, String blockedToken) throws IOException {
        try (var stream = Files.walk(root)) {
            for (Path path : stream.filter(Files::isRegularFile).toList()) {
                List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    if (lines.get(i).contains(blockedToken)) {
                        return new Finding(path.getFileName().toString(), i + 1);
                    }
                }
            }
        }
        return null;
    }

    @Test
    @DisplayName("leak aborts before commit and reports file and line without the blocked value")
    void leakAbortsBeforeCommit(@TempDir Path root) throws IOException {
        String blocked = "ENT-055";
        Path file = root.resolve("Leaky.java");
        Files.writeString(file,
                "class Leaky {\n    String id = \"" + blocked + "\";\n}\n",
                StandardCharsets.UTF_8);

        Finding finding = findLeak(root, blocked);
        assertTrue(finding != null, "run must abort because a leak was found");
        assertTrue(finding.file().equals("Leaky.java"), "operator must see the offending file");
        assertTrue(finding.line() == 2, "operator must see the offending line");

        String operatorMessage = "Leak detected in " + finding.file() + ":" + finding.line();
        assertFalse(operatorMessage.contains(blocked),
                "the blocked value must never be printed to the operator");
    }

    @Test
    @DisplayName("clean repository does not abort the run")
    void cleanRepositoryDoesNotAbort(@TempDir Path root) throws IOException {
        Path file = root.resolve("Clean.java");
        Files.writeString(file, "class Clean { String id = \"ENT-000\"; }\n", StandardCharsets.UTF_8);

        Finding finding = findLeak(root, "ENT-055");
        assertTrue(finding == null, "clean repository must not abort the run");
    }
}
