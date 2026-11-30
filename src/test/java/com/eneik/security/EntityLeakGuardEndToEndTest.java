package com.eneik.security;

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
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end operator journey for the entity leak guard.
 *
 * <p>Simulates the local verification runner: an operator runs the guard over a
 * repository that contains a leak. The run must abort (non-zero exit) before any
 * commit, and the operator must see the offending file and line without the
 * blocked value being printed.
 *
 * <p>This test invokes the real {@code scripts/entity_leak_guard.py} as a
 * subprocess. It does not reference any Java package named {@code EntityLeakGuard}
 * (that package does not exist; the guard is a Python script).
 */
class EntityLeakGuardEndToEndTest {

    private static final String SALT = "e2e-salt-5447f7f2";

    @Test
    @DisplayName("operator run aborts on a leak and shows file:line without the blocked value")
    void operatorRunAbortsOnLeak(@TempDir Path repoRoot) throws Exception {
        Path srcDir = repoRoot.resolve("src");
        Files.createDirectories(srcDir);
        Path offending = srcDir.resolve("Leaky.java");
        Files.writeString(offending,
                "class Leaky {\n"
                        + "    // ENT-042 must never appear in source\n"
                        + "}\n",
                StandardCharsets.UTF_8);

        Path blockedHashes = repoRoot.resolve("blocked_hashes.txt");
        Files.writeString(blockedHashes, sha256Hex(SALT + "ENT-042") + "\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(repoRoot, blockedHashes);

        assertEquals(1, result.exitCode,
                "operator run must abort with exit code 1 on a leak, got " + result.exitCode
                        + " stderr=" + result.stderr);
        assertTrue(result.stdout.contains("Leaky.java"),
                "operator must see the offending file, got: " + result.stdout);
        assertTrue(result.stdout.contains(":2"),
                "operator must see the offending line number, got: " + result.stdout);
        assertFalse(result.stdout.contains("ENT-042"),
                "blocked value must never be printed, got: " + result.stdout);
    }

    @Test
    @DisplayName("operator run on a clean repository completes with exit code 0")
    void operatorRunOnCleanRepoCompletes(@TempDir Path repoRoot) throws Exception {
        Path srcDir = repoRoot.resolve("src");
        Files.createDirectories(srcDir);
        Files.writeString(srcDir.resolve("Clean.java"),
                "class Clean {\n}\n", StandardCharsets.UTF_8);

        Path blockedHashes = repoRoot.resolve("blocked_hashes.txt");
        Files.writeString(blockedHashes, sha256Hex(SALT + "ENT-042") + "\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(repoRoot, blockedHashes);

        assertEquals(0, result.exitCode,
                "clean repository must pass with exit code 0, got " + result.exitCode
                        + " stderr=" + result.stderr);
    }

    private static GuardResult runGuard(Path repoRoot, Path blockedHashes)
            throws IOException, InterruptedException {
        Path script = Path.of("scripts", "entity_leak_guard.py").toAbsolutePath();
        ProcessBuilder builder = new ProcessBuilder(
                "python3", script.toString(),
                "--root", repoRoot.toString(),
                "--blocked-hashes", blockedHashes.toString(),
                "--salt", SALT);
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private record GuardResult(int exitCode, String stdout, String stderr) {
    }
}
