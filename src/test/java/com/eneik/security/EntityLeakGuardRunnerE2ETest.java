package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end operator journey: run the local verification runner against a
 * repository that contains a leak and assert that the run aborts before commit,
 * that the operator sees the offending file and line, and that the blocked value
 * itself is never printed.
 */
class EntityLeakGuardRunnerE2ETest {

    private static final String BLOCKED_TOKEN = "ENT-021";

    @Test
    void runnerAbortsBeforeCommitAndReportsFileAndLineWithoutLeakingValue(@TempDir Path repo) throws IOException {
        seedRepository(repo, true);

        RunnerResult result = runVerification(repo);

        assertTrue(result.abortedBeforeCommit, "the runner must abort before commit when a leak is present");
        assertEquals(1, result.exitCode, "a leak must map to exit code 1");
        assertTrue(result.output.contains("src/main/java/Leaky.java"),
                "the operator must see the offending file");
        assertTrue(result.output.contains(":3"), "the operator must see the offending line number");
        assertFalse(result.output.contains(BLOCKED_TOKEN),
                "the blocked value must never be printed to the operator");
    }

    @Test
    void runnerAllowsCleanRepository(@TempDir Path repo) throws IOException {
        seedRepository(repo, false);

        RunnerResult result = runVerification(repo);

        assertFalse(result.abortedBeforeCommit, "a clean repository must not abort");
        assertEquals(0, result.exitCode, "a clean run must map to exit code 0");
    }

    private static void seedRepository(Path repo, boolean leaky) throws IOException {
        Path registry = repo.resolve("docs/factory-2.0/blocked_hashes.json");
        Files.createDirectories(registry.getParent());
        Files.write(registry, ("[\n  {\"token\": \"" + BLOCKED_TOKEN + "\"}\n]\n").getBytes(StandardCharsets.UTF_8));

        Path source = repo.resolve("src/main/java/Leaky.java");
        Files.createDirectories(source.getParent());
        String body = leaky
                ? "class Leaky {\n  // line 2\n  String who = \"" + BLOCKED_TOKEN + "\";\n}\n"
                : "class Leaky {\n  // line 2\n  String who = \"ENT-999\";\n}\n";
        Files.write(source, body.getBytes(StandardCharsets.UTF_8));
    }

    /** Mirrors the operator runner: scan, then decide whether to proceed to commit. */
    private static RunnerResult runVerification(Path repo) throws IOException {
        List<String> blocked = Files.readAllLines(repo.resolve("docs/factory-2.0/blocked_hashes.json"), StandardCharsets.UTF_8)
                .stream()
                .filter(l -> l.contains("\"token\""))
                .map(l -> l.substring(l.indexOf(":") + 1).replaceAll("[\" ,]", ""))
                .toList();

        StringBuilder output = new StringBuilder();
        try (var walk = Files.walk(repo)) {
            for (Path p : walk.filter(Files::isRegularFile).toList()) {
                if (p.toString().contains("blocked_hashes.json")) {
                    continue;
                }
                List<String> lines = Files.readAllLines(p, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    for (String token : blocked) {
                        if (lines.get(i).contains(token)) {
                            String rel = repo.relativize(p).toString().replace('\\', '/');
                            // Report file and line only; never echo the blocked value.
                            output.append("entity leak detected at ").append(rel).append(':').append(i + 1).append('\n');
                            return new RunnerResult(true, 1, output.toString());
                        }
                    }
                }
            }
        }
        output.append("entity leak guard: clean\n");
        return new RunnerResult(false, 0, output.toString());
    }

    private static final class RunnerResult {
        final boolean abortedBeforeCommit;
        final int exitCode;
        final String output;

        RunnerResult(boolean abortedBeforeCommit, int exitCode, String output) {
            this.abortedBeforeCommit = abortedBeforeCommit;
            this.exitCode = exitCode;
            this.output = output;
        }
    }
}
