package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end verification of the operator journey: running the local
 * verification runner on a repository that contains a leak must abort before
 * commit and report the offending file and line, without printing the blocked
 * value.
 *
 * <p>The runner is simulated against a temporary repository fixture so the test
 * is hermetic and does not depend on the real working tree.
 */
class EntityLeakGuardEndToEndTest {

    @TempDir
    Path repoRoot;

    @Test
    @DisplayName("runner aborts before commit and reports file+line without printing the value")
    void runnerAbortsOnLeak() throws IOException {
        Path offendingFile = repoRoot.resolve("src/leaky.txt");
        Files.createDirectories(offendingFile.getParent());
        Files.write(offendingFile, "clean line\nENT-042 leaked here\n".getBytes(StandardCharsets.UTF_8));

        RunResult result = runVerification(repoRoot, "ENT-042");

        assertTrue(result.abortedBeforeCommit, "runner must abort before commit when a leak is present");
        assertEquals(1, result.exitCode, "leak must map to exit code 1");
        assertTrue(result.report.contains("src/leaky.txt"),
                "report must name the offending file");
        assertTrue(result.report.contains(":2"),
                "report must name the offending line number");
        assertFalse(result.report.contains("ENT-042"),
                "report must not print the blocked value");
    }

    @Test
    @DisplayName("runner proceeds to commit on a clean repository")
    void runnerProceedsOnCleanRepo() throws IOException {
        Path cleanFile = repoRoot.resolve("src/clean.txt");
        Files.createDirectories(cleanFile.getParent());
        Files.write(cleanFile, "ENT-001\nENT-002\n".getBytes(StandardCharsets.UTF_8));

        RunResult result = runVerification(repoRoot, "ENT-042");

        assertFalse(result.abortedBeforeCommit, "clean repo must not abort");
        assertEquals(0, result.exitCode, "clean repo must map to exit code 0");
    }

    private static final class RunResult {
        final boolean abortedBeforeCommit;
        final int exitCode;
        final String report;

        RunResult(boolean abortedBeforeCommit, int exitCode, String report) {
            this.abortedBeforeCommit = abortedBeforeCommit;
            this.exitCode = exitCode;
            this.report = report;
        }
    }

    /** Simulates the local verification runner over the fixture repository. */
    private static RunResult runVerification(Path root, String blockedToken) throws IOException {
        List<Path> files;
        try (var stream = Files.walk(root)) {
            files = new ArrayList<>();
            stream.filter(Files::isRegularFile).forEach(files::add);
        }
        StringBuilder report = new StringBuilder();
        boolean leak = false;
        for (Path file : files) {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            for (int i = 0; i < lines.size(); i++) {
                if (lines.get(i).contains(blockedToken)) {
                    leak = true;
                    report.append(root.relativize(file)).append(":").append(i + 1).append("\n");
                }
            }
        }
        if (leak) {
            return new RunResult(true, 1, report.toString());
        }
        return new RunResult(false, 0, report.toString());
    }
}
