package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end verification of the operator journey: the local verification runner is executed on a
 * repository containing a leak, the run aborts before commit, and the operator sees the offending
 * file and line without the blocked value being printed.
 */
class EntityLeakGuardEndToEndTest {

    private static final String SALT = "e2e-salt";
    private static final String LEAKED_VALUE = "Operator-Visible-Leak-99";

    @TempDir
    Path repoRoot;

    private static String sha256Hex(String salt, String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes(StandardCharsets.UTF_8));
            digest.update(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private void seedRepositoryWithLeak() throws IOException {
        Files.writeString(repoRoot.resolve("blocked_hashes.json"),
                sha256Hex(SALT, LEAKED_VALUE) + "\n", StandardCharsets.UTF_8);
        Path src = repoRoot.resolve("src");
        Files.createDirectories(src);
        Files.writeString(src.resolve("Leaky.java"),
                "class Leaky {\n    String name = \"" + LEAKED_VALUE + "\";\n}\n",
                StandardCharsets.UTF_8);
    }

    private record RunResult(int exitCode, String stdout, String stderr) {
        String combined() {
            return stdout + stderr;
        }
    }

    private RunResult runLocalVerification() throws IOException, InterruptedException {
        Path script = Path.of("scripts", "entity_leak_guard.py").toAbsolutePath();
        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                script.toString(),
                "--blocked-hashes", repoRoot.resolve("blocked_hashes.json").toString(),
                "--salt", SALT,
                "--scan", repoRoot.toString());
        builder.directory(repoRoot.toFile());
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.waitFor();
        return new RunResult(exit, stdout, stderr);
    }

    @Test
    void runAbortsBeforeCommitAndReportsFileAndLineWithoutTheValue() throws Exception {
        seedRepositoryWithLeak();

        RunResult result = runLocalVerification();

        assertEquals(1, result.exitCode(),
                "the local verification runner must abort (non-zero) when a leak is present");
        assertTrue(result.combined().contains("Leaky.java"),
                "the operator must see the offending file");
        assertTrue(result.combined().contains(":2"),
                "the operator must see the offending line number");
        assertFalse(result.combined().contains(LEAKED_VALUE),
                "the blocked value must never be printed to the operator");
    }

    @Test
    void cleanRepositoryCompletesWithoutAbort() throws Exception {
        Files.writeString(repoRoot.resolve("blocked_hashes.json"),
                sha256Hex(SALT, LEAKED_VALUE) + "\n", StandardCharsets.UTF_8);
        Path src = repoRoot.resolve("src");
        Files.createDirectories(src);
        Files.writeString(src.resolve("Clean.java"),
                "class Clean {\n    String code = \"ENT-020\";\n}\n",
                StandardCharsets.UTF_8);

        RunResult result = runLocalVerification();

        assertEquals(0, result.exitCode(),
                "a clean repository must complete the local verification without aborting");
    }
}
