package com.example.registry;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies the blocked-hash leak guard catches an injected blocked token and
 * returns a non-zero exit code, and stays clean otherwise.
 */
class EntityLeakGuardTest {

    private static final String BLOCKED_TOKEN = "injected-blocked-token-9d876259";

    @TempDir
    Path tempDir;

    private static String sha256Hex(String value) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void guardReturnsNonZeroWhenBlockedTokenIsInjected() throws Exception {
        Path blocked = tempDir.resolve("blocked.json");
        Files.writeString(blocked, "{\"blocked_hashes\": [\"" + sha256Hex(BLOCKED_TOKEN) + "\"]}");

        Path scanned = tempDir.resolve("scanned.txt");
        Files.writeString(scanned, "clean line\n" + BLOCKED_TOKEN + "\n");

        int exitCode = runGuard(blocked, scanned);
        assertThat(exitCode).isNotZero();
    }

    @Test
    void guardReturnsZeroWhenNoBlockedTokenPresent() throws Exception {
        Path blocked = tempDir.resolve("blocked.json");
        Files.writeString(blocked, "{\"blocked_hashes\": [\"" + sha256Hex(BLOCKED_TOKEN) + "\"]}");

        Path scanned = tempDir.resolve("scanned.txt");
        Files.writeString(scanned, "nothing to see here\n");

        int exitCode = runGuard(blocked, scanned);
        assertThat(exitCode).isZero();
    }

    private int runGuard(Path blocked, Path scanned) throws IOException, InterruptedException {
        Path script = Path.of("scripts", "entity_leak_guard.py");
        assertThat(Files.exists(script)).isTrue();
        ProcessBuilder builder = new ProcessBuilder(
                "python3", script.toString(),
                "--blocked", blocked.toString(),
                scanned.toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        process.getInputStream().readAllBytes();
        return process.waitFor();
    }
}
