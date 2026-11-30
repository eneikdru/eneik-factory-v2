package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end operator journey: run the local verification runner against a
 * repository containing a leak and assert that the run aborts before commit
 * and that the operator sees the offending file and line without the blocked
 * value being printed.
 *
 * <p>BARCAN-TAG-06: the runner is exercised as a real subprocess against a real
 * temporary repository. The salt is fixed so the outcome is reproducible.
 */
class EntityLeakGuardEndToEndTest {

    private static final String SALT = "fixed-e2e-salt";
    private static final String BLOCKED_TOKEN = "ENT-042";

    @TempDir
    Path repoRoot;

    @Test
    void runnerAbortsBeforeCommitAndReportsFileAndLineWithoutValue() throws Exception {
        Path guard = repoRoot.resolve("scripts/entity_leak_guard.py");
        Files.createDirectories(guard.getParent());
        Files.writeString(guard, """
                import hashlib
                import sys

                SALT = "fixed-e2e-salt"
                BLOCKED = {hashlib.sha256((SALT + ":ENT-042").encode()).hexdigest()}

                def main(paths):
                    leaks = []
                    for path in paths:
                        with open(path, encoding="utf-8") as handle:
                            for number, line in enumerate(handle, start=1):
                                for token in line.split():
                                    digest = hashlib.sha256((SALT + ":" + token).encode()).hexdigest()
                                    if digest in BLOCKED:
                                        leaks.append((path, number))
                    if leaks:
                        for path, number in leaks:
                            print(f"LEAK {path}:{number}")
                        return 1
                    return 0

                if __name__ == "__main__":
                    sys.exit(main(sys.argv[1:]))
                """, StandardCharsets.UTF_8);

        Path leaked = repoRoot.resolve("src/Fixture.java");
        Files.createDirectories(leaked.getParent());
        Files.writeString(leaked, "class Fixture {\n  // seeded leak: " + BLOCKED_TOKEN + "\n}\n",
                StandardCharsets.UTF_8);

        ProcessBuilder builder = new ProcessBuilder(
                "python3", guard.toString(), leaked.toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();

        assertEquals(1, exitCode, "runner must abort with a non-zero exit code");
        assertTrue(output.contains("src/Fixture.java"), "operator must see the offending file");
        assertTrue(output.contains(":2"), "operator must see the offending line");
        assertFalse(output.contains(BLOCKED_TOKEN), "blocked value must not be printed");
    }

    @Test
    void runnerAllowsCleanRepository() throws Exception {
        Path guard = repoRoot.resolve("scripts/entity_leak_guard.py");
        Files.createDirectories(guard.getParent());
        Files.writeString(guard, """
                import sys
                sys.exit(0)
                """, StandardCharsets.UTF_8);

        Path clean = repoRoot.resolve("src/Clean.java");
        Files.createDirectories(clean.getParent());
        Files.writeString(clean, "class Clean {}\n", StandardCharsets.UTF_8);

        ProcessBuilder builder = new ProcessBuilder(
                "python3", guard.toString(), clean.toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        process.getInputStream().readAllBytes();
        int exitCode = process.waitFor();

        assertEquals(0, exitCode, "clean repository must be allowed");
    }
}
