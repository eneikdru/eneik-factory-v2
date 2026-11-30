package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end verification of the entity leak guard script.
 *
 * <p>The guard is implemented as a Python script (scripts/entity_leak_guard.py), not as a Java
 * class. This test drives the real script against fixture repositories and asserts the operator
 * journey: a repository containing a leak aborts before commit and reports the offending file and
 * line without printing the blocked value.
 */
class EntityLeakGuardEndToEndTest {

    private static final String BLOCKED_TOKEN = "Zaphod-Beeblebrox-Secret";

    @Test
    void leakyRepositoryAbortsAndRedactsOffendingValue(@TempDir Path repo) throws Exception {
        Path leaky = repo.resolve("src/main/java/Leaky.java");
        Files.createDirectories(leaky.getParent());
        Files.writeString(
                leaky,
                "public class Leaky {\n"
                        + "    // " + BLOCKED_TOKEN + "\n"
                        + "}\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(repo);

        assertNotEquals(0, result.exitCode, "guard must abort on a leaky repository");
        assertTrue(
                result.stdout.contains("Leaky.java"),
                "operator must see the offending file, got: " + result.stdout);
        assertTrue(
                result.stdout.contains(":2") || result.stdout.contains("line 2"),
                "operator must see the offending line number, got: " + result.stdout);
        assertFalse(
                result.stdout.contains(BLOCKED_TOKEN),
                "blocked value must never be printed, got: " + result.stdout);
        assertFalse(
                result.stderr.contains(BLOCKED_TOKEN),
                "blocked value must never be printed to stderr, got: " + result.stderr);
    }

    @Test
    void cleanRepositoryIsAllowed(@TempDir Path repo) throws Exception {
        Path clean = repo.resolve("src/main/java/Clean.java");
        Files.createDirectories(clean.getParent());
        Files.writeString(
                clean,
                "public class Clean {\n    // ENT-001 SLOT-00\n}\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(repo);

        assertEquals(0, result.exitCode, "guard must allow a clean repository, got: " + result.stdout);
    }

    private GuardResult runGuard(Path repo) throws IOException, InterruptedException {
        Path script = locateGuardScript();
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toString());
        command.add("--root");
        command.add(repo.toString());

        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(repo.toFile());
        pb.redirectErrorStream(false);
        Process process = pb.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    private Path locateGuardScript() {
        Path cwd = Path.of("").toAbsolutePath();
        Path candidate = cwd.resolve("scripts/entity_leak_guard.py");
        if (Files.exists(candidate)) {
            return candidate;
        }
        Path parent = cwd.getParent();
        if (parent != null) {
            Path parentCandidate = parent.resolve("scripts/entity_leak_guard.py");
            if (Files.exists(parentCandidate)) {
                return parentCandidate;
            }
        }
        throw new IllegalStateException(
                "scripts/entity_leak_guard.py not found from working directory " + cwd);
    }

    private record GuardResult(int exitCode, String stdout, String stderr) {}
}
