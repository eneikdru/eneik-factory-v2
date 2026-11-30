package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EntityLeakGuardTest {

    @TempDir
    Path tempDir;

    private int runGuard(Path target, String token) throws IOException, InterruptedException {
        Path script = Path.of("scripts", "entity_leak_guard.py").toAbsolutePath();
        ProcessBuilder pb = new ProcessBuilder(
                "python3", script.toString(), target.toString(), "--tokens", token);
        pb.redirectErrorStream(true);
        Process process = pb.start();
        process.getInputStream().readAllBytes();
        return process.waitFor();
    }

    @Test
    void guardCatchesInjectedBlockedToken() throws Exception {
        Path file = tempDir.resolve("leak.txt");
        Files.writeString(file, "harmless\nBLOCKED_HASH_abc123\n", StandardCharsets.UTF_8);
        int exit = runGuard(tempDir, "BLOCKED_HASH_abc123");
        assertNotEquals(0, exit, "guard must return non-zero on injected blocked token");
    }

    @Test
    void guardPassesCleanTree() throws Exception {
        Path file = tempDir.resolve("clean.txt");
        Files.writeString(file, "nothing to see here\n", StandardCharsets.UTF_8);
        int exit = runGuard(tempDir, "BLOCKED_HASH_abc123");
        assertEquals(0, exit, "guard must return zero on a clean tree");
    }
}
