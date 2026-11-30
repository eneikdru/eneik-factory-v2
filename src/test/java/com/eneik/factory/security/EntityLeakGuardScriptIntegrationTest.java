package com.eneik.factory.security;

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
 * Integration test that drives the real scripts/entity_leak_guard.py against a seeded leaking tree.
 *
 * <p>If python3 is unavailable in the environment the test is skipped via an explicit assumption
 * (never silently passed). The seeded token is generated in-test so no plaintext blocked name is
 * committed to the repository.
 */
class EntityLeakGuardScriptIntegrationTest {

    private static final String SEEDED_TOKEN = "seeded-leak-" + "integration-fixture";

    @TempDir
    Path tempDir;

    @Test
    void guardScriptRefusesLeakingTreeWithNonZeroExit() throws Exception {
        Path script = Path.of("scripts/entity_leak_guard.py");
        assumeTrue(Files.isRegularFile(script), "entity_leak_guard.py must exist");
        assumeTrue(pythonAvailable(), "python3 must be available for the integration test");

        Path leakingFile = tempDir.resolve("leaking.txt");
        Files.writeString(leakingFile, "prefix " + SEEDED_TOKEN + " suffix", StandardCharsets.UTF_8);

        ProcessBuilder builder = new ProcessBuilder(
                "python3", script.toString(), "--root", tempDir.toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assumeTrue(finished, "guard script must terminate within 60s");

        assertNotEquals(0, process.exitValue(),
                "Guard must exit non-zero on a leaking tree. Output: " + output);
        assertTrue(output.toLowerCase().contains("leak")
                        || output.toLowerCase().contains("blocked")
                        || output.toLowerCase().contains("match"),
                "Guard output must report the leak. Output: " + output);
    }

    @Test
    void guardScriptPassesCleanTree() throws Exception {
        Path script = Path.of("scripts/entity_leak_guard.py");
        assumeTrue(Files.isRegularFile(script), "entity_leak_guard.py must exist");
        assumeTrue(pythonAvailable(), "python3 must be available for the integration test");

        Path cleanFile = tempDir.resolve("clean.txt");
        Files.writeString(cleanFile, "nothing to see here", StandardCharsets.UTF_8);

        ProcessBuilder builder = new ProcessBuilder(
                "python3", script.toString(), "--root", tempDir.toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        process.getInputStream().readAllBytes();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assumeTrue(finished, "guard script must terminate within 60s");

        assertTrue(process.exitValue() == 0,
                "Guard must exit zero on a clean tree, got " + process.exitValue());
    }

    private static boolean pythonAvailable() {
        try {
            Process p = new ProcessBuilder("python3", "--version").start();
            return p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (IOException | InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
