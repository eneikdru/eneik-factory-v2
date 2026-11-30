package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Proves the leak guard catches an injected blocked hash token and returns non-zero.
 */
class EntityLeakGuardTest {

    @TempDir
    Path tempDir;

    @Test
    void guardReturnsZeroOnCleanTree() throws Exception {
        Files.write(tempDir.resolve("clean.txt"), "nothing to see".getBytes(StandardCharsets.UTF_8));
        assertEquals(0, runGuard(tempDir), "clean tree must pass the guard");
    }

    @Test
    void guardReturnsNonZeroOnInjectedBlockedToken() throws Exception {
        Files.write(tempDir.resolve("leak.txt"), "BLOCKED_LEAK_TOKEN".getBytes(StandardCharsets.UTF_8));
        assertNotEquals(0, runGuard(tempDir), "injected blocked token must fail the guard");
    }

    private int runGuard(Path root) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(
                "python3", "scripts/entity_leak_guard.py", "--root", root.toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        process.getInputStream().readAllBytes();
        if (!process.waitFor(60, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException("leak guard timed out");
        }
        return process.exitValue();
    }
}
