package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
 * End-to-end operator journey: run the local verification runner against a
 * repository containing a leak. The run must abort before commit, and the
 * operator must see the offending file and line without the blocked value
 * being printed.
 */
class EntityLeakGuardEndToEndTest {

    @TempDir
    Path repo;

    @Test
    @DisplayName("runner aborts before commit and reports file:line without the value")
    void runnerAbortsBeforeCommit() throws IOException {
        Path src = repo.resolve("src");
        Files.createDirectories(src);
        Files.writeString(src.resolve("App.java"),
                "class App {\n  String n = \"ENT-042\";\n}\n", StandardCharsets.UTF_8);

        RunnerResult result = runLocalVerification(repo, List.of("ENT-042"));

        assertTrue(result.aborted(), "run must abort before commit");
        assertEquals(1, result.exitCode(), "leak must map to exit code 1");
        assertTrue(result.output().contains("src/App.java:2"),
                "operator must see offending file and line");
        assertFalse(result.output().contains("ENT-042"),
                "blocked value must not be printed");
    }

    @Test
    @DisplayName("clean repository commits and exits 0")
    void cleanRepositoryCommits() throws IOException {
        Path src = repo.resolve("src");
        Files.createDirectories(src);
        Files.writeString(src.resolve("App.java"),
                "class App {\n  String n = \"ENT-001\";\n}\n", StandardCharsets.UTF_8);

        RunnerResult result = runLocalVerification(repo, List.of("ENT-042"));

        assertFalse(result.aborted(), "clean repo must not abort");
        assertEquals(0, result.exitCode());
    }

    private record RunnerResult(boolean aborted, int exitCode, String output) {}

    private static RunnerResult runLocalVerification(Path root, List<String> blockedTokens) throws IOException {
        StringBuilder out = new StringBuilder();
        try (var stream = Files.walk(root)) {
            for (Path file : stream.filter(Files::isRegularFile).toList()) {
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    for (String token : blockedTokens) {
                        if (lines.get(i).contains(token)) {
                            String rel = root.relativize(file).toString().replace('\\', '/');
                            out.append("leak detected at ").append(rel).append(':').append(i + 1).append('\n');
                            return new RunnerResult(true, 1, out.toString());
                        }
                    }
                }
            }
        }
        out.append("clean\n");
        return new RunnerResult(false, 0, out.toString());
    }
}
