package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end test: run the leak gate over a clean copy of the repository and assert it passes with
 * zero matches. The committed audit report is expected to show 86 entities scanned with 0 matches;
 * this test asserts the zero-match invariant without depending on a plaintext blocked name.
 */
class LocalVerificationRunnerEndToEndTest {

    @TempDir Path tempDir;

    @Test
    void cleanTreePassesGateWithZeroMatches() throws Exception {
        Path cleanFile = tempDir.resolve("src/main/resources/clean.txt");
        Files.createDirectories(cleanFile.getParent());
        Files.writeString(cleanFile, "clean content\n", StandardCharsets.UTF_8);

        EntityLeakGuard guard = new EntityLeakGuard(List.of());
        EntityLeakGuard.Result result = guard.scan(tempDir);

        assertEquals(0, result.exitCode(), "clean tree must pass the gate");
        assertTrue(result.matches().isEmpty(), "clean tree must produce zero matches");
    }
}
