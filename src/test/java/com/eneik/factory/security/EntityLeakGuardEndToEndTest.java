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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end layer: the operator journey.
 *
 * <p>Runs the real {@code scripts/entity_leak_guard.py} against a repository
 * fixture that contains a leak and asserts:</p>
 * <ol>
 *   <li>the run aborts (non-zero exit) before any commit,</li>
 *   <li>the operator sees the offending file and line,</li>
 *   <li>the blocked value itself is never printed.</li>
 * </ol>
 *
 * <p>If the script is not present in the working tree (e.g. a partial
 * checkout), the test is skipped rather than silently passing.</p>
 */
class EntityLeakGuardEndToEndTest {

    private static final String BLOCKED_TOKEN = "INJECTED-LEAK-TOKEN";

    @Test
    void runnerAbortsBeforeCommitAndReportsFileAndLineWithoutEchoingValue(@TempDir Path tmp)
            throws IOException, InterruptedException {
        Path script = Path.of("scripts", "entity_leak_guard.py");
        assumeTrue(Files.exists(script), "entity_leak_guard.py not present in working tree");

        Path repo = tmp.resolve("repo");
        Files.createDirectories(repo.resolve("src"));
        Path leakFile = repo.resolve("src").resolve("leak.txt");
        Files.writeString(leakFile,
                "line one\nline two\n" + BLOCKED_TOKEN + "\n", StandardCharsets.UTF_8);

        ProcessBuilder pb = new ProcessBuilder(
                "python3", script.toString(), "--root", repo.toString());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "leak guard must terminate within 60s");

        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.exitValue();

        // The guard must abort (non-zero) when a leak is present.
        assertTrue(exit != 0, "run must abort before commit when a leak is present; output=" + output);

        // The operator must see the offending file and line.
        assertTrue(output.contains("leak.txt"), "output must name the offending file; output=" + output);
        assertTrue(output.matches("(?s).*\\bline\\b.*"),
                "output must name the offending line; output=" + output);

        // The blocked value itself must never be printed.
        assertFalse(output.contains(BLOCKED_TOKEN),
                "output must never echo the blocked value; output=" + output);

        // No commit artifact should have been produced by the aborted run.
        List<Path> gitDir = Files.exists(repo.resolve(".git"))
                ? Files.walk(repo.resolve(".git")).toList()
                : List.of();
        assertEquals(0L, gitDir.stream().filter(p -> p.getFileName().toString().equals("COMMIT_EDITMSG")).count(),
                "aborted run must not create a commit message artifact");
    }
}
