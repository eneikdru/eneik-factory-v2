package com.eneik.registry;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies the leak guard script catches an injected blocked token and exits
 * non-zero, and that a clean log passes.
 */
class EntityLeakGuardTest {

    @TempDir
    Path tempDir;

    @Test
    void guardCatchesInjectedBlockedToken() throws IOException, InterruptedException {
        Path blockedFile = tempDir.resolve("blocked.json");
        Files.writeString(blockedFile, "{\"blocked_hashes\": [\"deadbeefcafe\"]}", StandardCharsets.UTF_8);

        Path logFile = tempDir.resolve("resolution.log");
        Files.writeString(logFile, "DEBUG resolved ENT-042 token=deadbeefcafe", StandardCharsets.UTF_8);

        Process process = new ProcessBuilder(
                "python3", "scripts/entity_leak_guard.py",
                "--blocked-file", blockedFile.toString(),
                logFile.toString())
                .redirectErrorStream(true)
                .start();
        int exitCode = process.waitFor();

        assertThat(exitCode).isNotZero();
    }

    @Test
    void guardPassesCleanLog() throws IOException, InterruptedException {
        Path blockedFile = tempDir.resolve("blocked.json");
        Files.writeString(blockedFile, "{\"blocked_hashes\": [\"deadbeefcafe\"]}", StandardCharsets.UTF_8);

        Path logFile = tempDir.resolve("clean.log");
        Files.writeString(logFile, "DEBUG resolved ENT-042 slot=T3", StandardCharsets.UTF_8);

        Process process = new ProcessBuilder(
                "python3", "scripts/entity_leak_guard.py",
                "--blocked-file", blockedFile.toString(),
                logFile.toString())
                .redirectErrorStream(true)
                .start();
        int exitCode = process.waitFor();

        assertThat(exitCode).isZero();
    }
}
