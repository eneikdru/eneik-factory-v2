package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end verification of the operator journey.
 *
 * <p>Given a repository containing a leak, when the local verification runner is
 * executed, the run must abort before commit and the operator must see the offending
 * file and line without the blocked value being printed.
 *
 * <p>The guard is invoked through its real CLI surface
 * ({@code python3 scripts/entity_leak_guard.py}); no Java-side guard class is assumed
 * to exist.
 */
class EntityLeakGuardEndToEndTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";
    private static final String BLOCKED_HASHES = "docs/factory-2.0/blocked_hashes.json";
    private static final String FIXED_SALT = "qa-fixed-salt-0003";
    private static final String BLOCKED_VALUE = "INJECTED_BLOCKED_TOKEN_QA";

    @TempDir
    Path workspace;

    private Path sourceRepoRoot;

    @BeforeEach
    void prepareWorkspace() throws IOException {
        Path candidate = Path.of("").toAbsolutePath();
        while (candidate != null && !Files.exists(candidate.resolve(GUARD_SCRIPT))) {
            candidate = candidate.getParent();
        }
        assertTrue(candidate != null, "could not locate repository root containing " + GUARD_SCRIPT);
        sourceRepoRoot = candidate;

        copyIntoWorkspace(GUARD_SCRIPT);
        copyIntoWorkspace(BLOCKED_HASHES);
    }

    @Test
    @DisplayName("the runner aborts before commit and reports file+line without printing the blocked value")
    void runnerAbortsAndRedacts() throws Exception {
        Path leaking = workspace.resolve("src/app/Leaking.java");
        Files.createDirectories(leaking.getParent());
        Files.writeString(leaking,
                "class Leaking {\n"
                        + "    String a = \"ok\";\n"
                        + "    String b = \"" + BLOCKED_VALUE + "\";\n"
                        + "}\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(workspace.resolve("src"));

        assertNotEquals(0, result.exitCode, "run must abort before commit when a leak is present");

        String combined = result.stdout + result.stderr;
        assertTrue(combined.contains("Leaking.java"),
                "operator must see the offending file, got: " + combined);
        assertTrue(combined.contains(":3") || combined.contains("line 3"),
                "operator must see the offending line number, got: " + combined);
        assertFalse(combined.contains(BLOCKED_VALUE),
                "the blocked value itself must never be printed, got: " + combined);
    }

    private void copyIntoWorkspace(String relative) throws IOException {
        Path source = sourceRepoRoot.resolve(relative);
        Path target = workspace.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.copy(source, target);
    }

    private GuardResult runGuard(Path target) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(
                "python3",
                workspace.resolve(GUARD_SCRIPT).toString(),
                "--path", target.toString(),
                "--salt", FIXED_SALT);
        pb.directory(workspace.toFile());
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

    private record GuardResult(int exitCode, String stdout, String stderr) {
    }
}
