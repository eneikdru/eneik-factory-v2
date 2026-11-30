package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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
 * Integration test that drives the real {@code scripts/entity_leak_guard.py}
 * against a seeded leaking tree. The guard must refuse the run and exit
 * non-zero; a clean tree must exit zero.
 */
class EntityLeakGuardScriptIntegrationTest {

    private static final String BLOCKED_TOKEN = "injected-blocked-token-91fbd29e";

    @Test
    void guardRefusesSeededLeakingTree(@TempDir Path tempDir) throws Exception {
        Path script = Path.of("scripts", "entity_leak_guard.py");
        assumeTrue(Files.isRegularFile(script), "entity_leak_guard.py must exist in the repository");

        Path leakingFile = tempDir.resolve("seeded-leak.txt");
        Files.writeString(leakingFile, BLOCKED_TOKEN + "\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(script, tempDir);

        assertNotEquals(0, result.exitCode(), "guard must exit non-zero on a leaking tree");
        assertTrue(
                result.output().contains("seeded-leak.txt") || result.output().toLowerCase().contains("leak"),
                "guard output must identify the leak; got: " + result.output());
    }

    @Test
    void guardPassesCleanTree(@TempDir Path tempDir) throws Exception {
        Path script = Path.of("scripts", "entity_leak_guard.py");
        assumeTrue(Files.isRegularFile(script), "entity_leak_guard.py must exist in the repository");

        Files.writeString(tempDir.resolve("clean.txt"), "clean content\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(script, tempDir);

        assertEquals(0, result.exitCode(), "guard must exit zero on a clean tree; got: " + result.output());
    }

    private static ProcessResult runGuard(Path script, Path root) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(
                List.of("python3", script.toString(), "--root", root.toString()));
        builder.redirectErrorStream(true);
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return new ProcessResult(process.exitValue(), output);
    }

    private record ProcessResult(int exitCode, String output) {}
}
