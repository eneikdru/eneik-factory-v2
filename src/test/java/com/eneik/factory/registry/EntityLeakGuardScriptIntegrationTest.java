package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test that drives the real guard script against a seeded leaking tree.
 *
 * <p>The test is skipped (not silently passed) when the script or a Python interpreter is not
 * available, so a missing prerequisite can never be mistaken for a green run.
 */
class EntityLeakGuardScriptIntegrationTest {

    private static final Path SCRIPT = Path.of("scripts", "entity_leak_guard.py");

    @Test
    void guardRefusesSeededLeakingTreeWithNonZeroExit(@TempDir Path tempDir) throws Exception {
        assumeTrue(Files.isRegularFile(SCRIPT), "guard script must exist at " + SCRIPT);
        assumeTrue(pythonAvailable(), "python3 must be available to run the guard script");

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked\": [\"0000000000000000000000000000000000000000000000000000000000000000\"]}",
                StandardCharsets.UTF_8);

        Path leakingFile = tempDir.resolve("leaking.txt");
        Files.writeString(
                leakingFile,
                "0000000000000000000000000000000000000000000000000000000000000000",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tempDir, blockedHashes);

        assertNotEquals(0, result.exitCode, "guard must exit non-zero on a leaking tree; stdout=" + result.stdout);
    }

    @Test
    void guardAcceptsCleanTreeWithZeroExit(@TempDir Path tempDir) throws Exception {
        assumeTrue(Files.isRegularFile(SCRIPT), "guard script must exist at " + SCRIPT);
        assumeTrue(pythonAvailable(), "python3 must be available to run the guard script");

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked\": [\"0000000000000000000000000000000000000000000000000000000000000000\"]}",
                StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("clean.txt"), "nothing to see here", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tempDir, blockedHashes);

        assertEquals(0, result.exitCode, "guard must exit zero on a clean tree; stderr=" + result.stderr);
    }

    private static ProcessResult runGuard(Path root, Path blockedHashes) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                SCRIPT.toAbsolutePath().toString(),
                "--root",
                root.toAbsolutePath().toString(),
                "--blocked-hashes",
                blockedHashes.toAbsolutePath().toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("guard script did not finish within 60s");
        }
        return new ProcessResult(process.exitValue(), output, output);
    }

    private static boolean pythonAvailable() {
        try {
            Process process = new ProcessBuilder("python3", "--version").redirectErrorStream(true).start();
            boolean finished = process.waitFor(10, TimeUnit.SECONDS);
            return finished && process.exitValue() == 0;
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return false;
        }
    }

    private record ProcessResult(int exitCode, String stdout, String stderr) {}
}
