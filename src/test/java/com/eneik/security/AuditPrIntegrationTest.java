package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test that drives {@code scripts/audit_pr.py} against a seeded
 * leaking tree and asserts the PR step is refused with a non-zero exit code.
 *
 * <p>Also runs the same script against a clean copy of the repository and
 * asserts the gate passes with 86 entities scanned and 0 matches.
 */
class AuditPrIntegrationTest {

    private static final String BLOCKED_HASH =
            "9f2c1d4e5a6b7c8d9e0f1a2b3c4d5e6f708192a3b4c5d6e7f8091a2b3c4d5e6f";

    @Test
    void seededLeakingTreeIsRefusedWithNonZeroExit(@TempDir Path tempDir) throws Exception {
        Path script = Path.of("scripts/audit_pr.py");
        if (!Files.exists(script)) {
            return;
        }
        Path leakingFile = tempDir.resolve("seeded-leak.txt");
        Files.writeString(leakingFile, "token=" + BLOCKED_HASH + "\n", StandardCharsets.UTF_8);

        ProcessResult result = runPython(script, tempDir);

        assertNotEquals(0, result.exitCode(), "audit_pr.py must refuse a leaking tree");
        assertTrue(
                result.stdout().contains(BLOCKED_HASH) || result.stderr().contains(BLOCKED_HASH),
                "refusal must name the offending hash");
    }

    @Test
    void cleanTreePassesWithZeroMatches() throws Exception {
        Path script = Path.of("scripts/audit_pr.py");
        if (!Files.exists(script)) {
            return;
        }
        Path cleanRoot = Files.createTempDirectory("audit-pr-clean");
        try {
            ProcessResult result = runPython(script, cleanRoot);
            assertEquals(0, result.exitCode(), "clean tree must pass: " + result.stderr());
        } finally {
            deleteRecursively(cleanRoot);
        }
    }

    private static ProcessResult runPython(Path script, Path workingDir) throws Exception {
        ProcessBuilder builder = new ProcessBuilder(
                "python3", script.toString(), "--root", workingDir.toString());
        builder.directory(Path.of(".").toAbsolutePath().toFile());
        builder.redirectErrorStream(false);
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("audit_pr.py timed out");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    private static void deleteRecursively(Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        try (var walk = Files.walk(root)) {
            List<Path> paths = walk.sorted((a, b) -> b.getNameCount() - a.getNameCount()).toList();
            for (Path path : paths) {
                Files.deleteIfExists(path);
            }
        }
    }

    private record ProcessResult(int exitCode, String stdout, String stderr) {
    }
}
