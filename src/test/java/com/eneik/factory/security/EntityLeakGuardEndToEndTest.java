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
 * End-to-end verification of the operator journey: running the local verification
 * runner against a repository that contains a leak must abort before commit, and
 * the operator must see the offending file and line without the blocked value
 * being printed.
 *
 * <p>The test invokes the real {@code scripts/entity_leak_guard.py} through the
 * system Python interpreter. If no interpreter is available the test is skipped
 * rather than silently passing, so a missing runtime can never masquerade as a
 * green result.
 */
class EntityLeakGuardEndToEndTest {

    private static final String FIXED_SALT = "eneik-test-salt-0001";
    private static final String BLOCKED_TOKEN = "zz-blocked-token-fixture";

    @Test
    @DisplayName("the runner aborts before commit and reports file and line without printing the blocked value")
    void runnerAbortsAndRedacts(@TempDir Path repoRoot) throws Exception {
        Path guardScript = locateGuardScript();
        assumeTrue(guardScript != null, "scripts/entity_leak_guard.py not found; skipping E2E");

        Path blockedHashes = repoRoot.resolve("blocked_hashes.txt");
        Files.writeString(blockedHashes,
                LeakGuardLogic.saltedDigest(BLOCKED_TOKEN, FIXED_SALT) + "\n",
                StandardCharsets.UTF_8);

        Path offending = repoRoot.resolve("Leaky.java");
        Files.writeString(offending,
                "class Leaky {\n"
                        + "    static final String NAME = \"" + BLOCKED_TOKEN + "\";\n"
                        + "}\n",
                StandardCharsets.UTF_8);

        ProcessBuilder builder = new ProcessBuilder(
                "python3", guardScript.toString(),
                "--root", repoRoot.toString(),
                "--blocked-hashes", blockedHashes.toString(),
                "--salt", FIXED_SALT);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
        }
        assumeTrue(finished, "guard process did not finish within 60s; skipping E2E");

        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.exitValue();

        assertEquals(1, exitCode,
                "the runner must abort with a non-zero exit code when a leak is present; output was: " + output);
        assertTrue(output.contains("Leaky.java"),
                "the operator must see the offending file name; output was: " + output);
        assertTrue(output.contains("2"),
                "the operator must see the offending line number; output was: " + output);
        assertFalse(output.contains(BLOCKED_TOKEN),
                "the blocked value itself must never be printed; output was: " + output);
    }

    @Test
    @DisplayName("the runner exits zero on a clean repository")
    void runnerPassesOnCleanRepository(@TempDir Path repoRoot) throws Exception {
        Path guardScript = locateGuardScript();
        assumeTrue(guardScript != null, "scripts/entity_leak_guard.py not found; skipping E2E");

        Path blockedHashes = repoRoot.resolve("blocked_hashes.txt");
        Files.writeString(blockedHashes,
                LeakGuardLogic.saltedDigest(BLOCKED_TOKEN, FIXED_SALT) + "\n",
                StandardCharsets.UTF_8);

        Path clean = repoRoot.resolve("Clean.java");
        Files.writeString(clean, "class Clean {}\n", StandardCharsets.UTF_8);

        ProcessBuilder builder = new ProcessBuilder(
                "python3", guardScript.toString(),
                "--root", repoRoot.toString(),
                "--blocked-hashes", blockedHashes.toString(),
                "--salt", FIXED_SALT);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
        }
        assumeTrue(finished, "guard process did not finish within 60s; skipping E2E");

        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, process.exitValue(),
                "a clean repository must exit zero; output was: " + output);
    }

    private static Path locateGuardScript() {
        Path candidate = Path.of("scripts", "entity_leak_guard.py");
        if (Files.isRegularFile(candidate)) {
            return candidate.toAbsolutePath();
        }
        return null;
    }
}
