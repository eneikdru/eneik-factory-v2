package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test that drives the real {@code scripts/entity_leak_guard.py} against a seeded
 * leaking tree. The obligation: the gate must return a non-zero exit code when a leak exists.
 */
class EntityLeakGuardScriptIntegrationTest {

    private static final String BLOCKED_TOKEN = "blocked-token-fixture-91fbd29e";

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("leak guard script exits non-zero on a seeded leaking tree")
    void scriptExitsNonZeroOnLeak() throws Exception {
        Path script = Paths.get("scripts", "entity_leak_guard.py");
        assumeTrue(Files.isRegularFile(script), "entity_leak_guard.py must exist for this integration test");

        Path tree = tempDir.resolve("leaking");
        Files.createDirectories(tree.resolve("src"));
        Files.writeString(tree.resolve("src").resolve("Leak.java"),
                "class Leak { String s = \"" + BLOCKED_TOKEN + "\"; }", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(script, tree);

        assertNotEquals(0, result.exitCode(), "guard must refuse a leaking tree with a non-zero exit code");
        assertTrue(result.output().toLowerCase().contains("leak") || result.output().toLowerCase().contains("blocked"),
                "guard output must name the leak condition, got: " + result.output());
    }

    @Test
    @DisplayName("leak guard script exits zero on a clean tree")
    void scriptExitsZeroOnCleanTree() throws Exception {
        Path script = Paths.get("scripts", "entity_leak_guard.py");
        assumeTrue(Files.isRegularFile(script), "entity_leak_guard.py must exist for this integration test");

        Path tree = tempDir.resolve("clean");
        Files.createDirectories(tree);
        Files.writeString(tree.resolve("Clean.java"), "class Clean { }", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(script, tree);

        assertEquals(0, result.exitCode(), "guard must pass a clean tree, got: " + result.output());
    }

    private static ProcessResult runGuard(Path script, Path tree) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(
                "python3", script.toString(), "--root", tree.toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        return new ProcessResult(process.exitValue(), output);
    }

    private record ProcessResult(int exitCode, String output) {}
}
