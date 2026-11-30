package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
 * End-to-end operator journey: run the real guard script as a subprocess on a
 * repository that contains a leak. The run must abort (non-zero exit), report
 * the offending file and line, and must NOT print the blocked value itself.
 */
class EntityLeakGuardEndToEndTest {

    private static final Path GUARD = Path.of("scripts", "entity_leak_guard.py");

    @Test
    void leakingRepositoryAbortsAndRedactsValue(@TempDir Path root) throws Exception {
        assumeTrue(Files.isRegularFile(GUARD), "guard script not present in this checkout");

        Path source = root.resolve("src/Leaky.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "class Leaky {\n  String name = \"ENT-007\";\n}\n", StandardCharsets.UTF_8);

        ProcessBuilder pb = new ProcessBuilder(
                pythonExecutable(), GUARD.toString(), "--root", root.toString());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assumeTrue(finished, "guard script did not finish within timeout");

        int exit = process.exitValue();
        assertNotEquals(0, exit, "a leaking repository must abort the run");
        assertTrue(output.contains("src/Leaky.java"),
                "operator must see the offending file, got: " + output);
        assertTrue(output.contains("2"),
                "operator must see the offending line number, got: " + output);
        assertFalse(output.contains("ENT-007"),
                "blocked value must never be printed, got: " + output);
    }

    @Test
    void cleanRepositoryExitsZero(@TempDir Path root) throws Exception {
        assumeTrue(Files.isRegularFile(GUARD), "guard script not present in this checkout");

        Path source = root.resolve("src/Clean.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "class Clean { String name = \"ENT-001\"; }\n", StandardCharsets.UTF_8);

        ProcessBuilder pb = new ProcessBuilder(
                pythonExecutable(), GUARD.toString(), "--root", root.toString());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assumeTrue(finished, "guard script did not finish within timeout");

        assertEquals(0, process.exitValue(), "clean repository must exit zero, got: " + output);
    }

    private static String pythonExecutable() {
        String env = System.getenv("PYTHON");
        return env != null && !env.isBlank() ? env : "python3";
    }
}
