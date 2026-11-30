package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end operator journey: run the local verification runner against a
 * repository that contains a leak.
 *
 * <p>Asserts that the run aborts before commit and that the operator sees the
 * offending file and line, while the blocked value itself is never printed.
 */
class EntityLeakGuardEndToEndTest {

    private static final Path GUARD_SCRIPT = Path.of("scripts", "entity_leak_guard.py");

    @Test
    @DisplayName("runner aborts on a leak and reports file+line without printing the value")
    void runnerAbortsOnLeak(@TempDir Path repo) throws IOException, InterruptedException {
        assumeTrue(Files.exists(GUARD_SCRIPT), "guard script must exist in the repository");

        Path leakyFile = repo.resolve("leaky.txt");
        Files.writeString(leakyFile, "line one\nENT-042\nline three\n", StandardCharsets.UTF_8);

        ProcessBuilder builder = new ProcessBuilder(
                "python3", GUARD_SCRIPT.toAbsolutePath().toString(), "--root", repo.toAbsolutePath().toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();

        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "guard runner must terminate within the timeout");

        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.exitValue();

        assertTrue(exitCode != 0, "a repository containing a leak must abort the run (non-zero exit)");
        assertTrue(output.contains("leaky.txt"), "operator must see the offending file: " + output);
        assertTrue(output.contains(":2") || output.contains("line 2"),
                "operator must see the offending line number: " + output);
        assertFalse(output.contains("ENT-042"),
                "the blocked value must never be printed: " + output);
    }

    @Test
    @DisplayName("runner succeeds on a clean repository")
    void runnerSucceedsOnCleanRepo(@TempDir Path repo) throws IOException, InterruptedException {
        assumeTrue(Files.exists(GUARD_SCRIPT), "guard script must exist in the repository");

        Files.writeString(repo.resolve("clean.txt"), "nothing to see here\n", StandardCharsets.UTF_8);

        ProcessBuilder builder = new ProcessBuilder(
                "python3", GUARD_SCRIPT.toAbsolutePath().toString(), "--root", repo.toAbsolutePath().toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();

        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "guard runner must terminate within the timeout");

        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, process.exitValue(), "a clean repository must pass: " + output);
    }
}
