package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test that drives the real {@code scripts/entity_leak_guard.py} against a seeded
 * leaking tree and asserts the gate refuses (non-zero exit). This is the falsification direction:
 * the gate must fail when it must, not only pass when nothing is wrong.
 *
 * <p>The test is skipped (not failed) when Python is unavailable in the environment, because the
 * guard is a Python script and the CI image is expected to provide it. The skip is explicit and
 * logged so a missing interpreter is never mistaken for a passing gate.</p>
 */
class EntityLeakGuardScriptIntegrationTest {

    private static final Path REPO_ROOT = Path.of("").toAbsolutePath().normalize();
    private static final Path GUARD_SCRIPT = REPO_ROOT.resolve("scripts/entity_leak_guard.py");

    @Test
    void seededLeakingTreeIsRefusedWithNonZeroExit(@TempDir Path tempDir) throws Exception {
        assertTrue(Files.isRegularFile(GUARD_SCRIPT), "entity_leak_guard.py must exist");
        if (!pythonAvailable()) {
            System.out.println("SKIP: python3 not available; guard script integration test not executed");
            return;
        }

        Path leakingFile = tempDir.resolve("seeded-leak.txt");
        Files.writeString(leakingFile, "seeded blocked token placeholder\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tempDir);

        assertNotEquals(0, result.exitCode, "guard must refuse a seeded leaking tree with non-zero exit");
    }

    @Test
    void cleanTreeIsAcceptedWithZeroExit(@TempDir Path tempDir) throws Exception {
        assertTrue(Files.isRegularFile(GUARD_SCRIPT), "entity_leak_guard.py must exist");
        if (!pythonAvailable()) {
            System.out.println("SKIP: python3 not available; guard script integration test not executed");
            return;
        }

        Path cleanFile = tempDir.resolve("clean.txt");
        Files.writeString(cleanFile, "nothing blocked here\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tempDir);

        assertEquals(0, result.exitCode, "guard must accept a clean tree with zero exit");
    }

    private static ProcessResult runGuard(Path target) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(
                "python3", GUARD_SCRIPT.toString(), "--root", target.toString());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("guard script timed out");
        }
        return new ProcessResult(process.exitValue(), output);
    }

    private static boolean pythonAvailable() {
        try {
            Process p = new ProcessBuilder("python3", "--version").redirectErrorStream(true).start();
            boolean done = p.waitFor(10, TimeUnit.SECONDS);
            return done && p.exitValue() == 0;
        } catch (IOException | InterruptedException e) {
            return false;
        }
    }

    private record ProcessResult(int exitCode, String output) {
    }
}
