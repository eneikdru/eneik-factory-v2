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
 * End-to-end operator journey: the local verification runner is executed as a real
 * subprocess against a repository containing a leak. The run must abort before
 * commit, and the operator must see the offending file and line without the blocked
 * value being printed.
 *
 * The runner is the repository's own {@code scripts/entity_leak_guard.py}. If the
 * script is not present in the working tree the test is skipped rather than faked,
 * so a green result always means the real runner executed.
 */
class EntityLeakGuardEndToEndTest {

    private static final String SEEDED_TOKEN = "ENT-042";

    private static Path locateGuardScript() {
        Path cwd = Path.of("").toAbsolutePath();
        for (Path candidate = cwd; candidate != null; candidate = candidate.getParent()) {
            Path script = candidate.resolve("scripts").resolve("entity_leak_guard.py");
            if (Files.isRegularFile(script)) {
                return script;
            }
        }
        return null;
    }

    private static boolean pythonAvailable() {
        try {
            Process p = new ProcessBuilder("python3", "--version")
                    .redirectErrorStream(true)
                    .start();
            return p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return false;
        }
    }

    private record RunResult(int exitCode, String stdout, String stderr) {
        String combined() {
            return stdout + "\n" + stderr;
        }
    }

    private static RunResult runGuard(Path script, Path repoRoot) throws Exception {
        Process process = new ProcessBuilder("python3", script.toString(), "--root", repoRoot.toString())
                .directory(repoRoot.toFile())
                .redirectErrorStream(false)
                .start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        return new RunResult(process.exitValue(), stdout, stderr);
    }

    @Test
    @DisplayName("E2E: a repository containing a leak aborts the run and reports file+line without the value")
    void leakAbortsRunAndRedactsValue(@TempDir Path repoRoot) throws Exception {
        Path script = locateGuardScript();
        assumeTrue(script != null, "scripts/entity_leak_guard.py not present in working tree");
        assumeTrue(pythonAvailable(), "python3 not available on PATH");

        Path src = Files.createDirectories(repoRoot.resolve("src"));
        Path leaky = src.resolve("Leaky.java");
        Files.writeString(leaky,
                "class Leaky {\n    String id = \"" + SEEDED_TOKEN + "\";\n}\n",
                StandardCharsets.UTF_8);

        RunResult result = runGuard(script, repoRoot);
        String output = result.combined();

        assertEquals(1, result.exitCode(),
                "a detected leak must abort the run with exit code 1; output was: " + output);
        assertTrue(output.contains("Leaky.java"),
                "operator must see the offending file name; output was: " + output);
        assertTrue(output.contains(":2") || output.contains("line 2"),
                "operator must see the offending line number; output was: " + output);
        assertFalse(output.contains(SEEDED_TOKEN),
                "the blocked value must never be printed; output was: " + output);
    }

    @Test
    @DisplayName("E2E: a clean repository completes the run without aborting")
    void cleanRepositoryCompletes(@TempDir Path repoRoot) throws Exception {
        Path script = locateGuardScript();
        assumeTrue(script != null, "scripts/entity_leak_guard.py not present in working tree");
        assumeTrue(pythonAvailable(), "python3 not available on PATH");

        Path src = Files.createDirectories(repoRoot.resolve("src"));
        Files.writeString(src.resolve("Clean.java"),
                "class Clean {\n    String id = \"ENT-001\";\n}\n",
                StandardCharsets.UTF_8);

        RunResult result = runGuard(script, repoRoot);

        assertEquals(0, result.exitCode(),
                "a clean repository must complete with exit code 0; output was: " + result.combined());
        assertFalse(result.combined().contains(SEEDED_TOKEN));
    }
}
