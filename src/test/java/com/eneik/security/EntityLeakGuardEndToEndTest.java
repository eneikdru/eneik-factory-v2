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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end operator journey: run the local verification runner against a repository that
 * contains a leak. The run must abort before commit and the operator must see the offending file
 * and line, without the blocked value being printed.
 */
class EntityLeakGuardEndToEndTest {

    private static final String SALT = "e2e-test-salt";
    private static final String LEAKED_TOKEN = "ENT-086";

    @TempDir
    Path repoRoot;

    @Test
    void runnerAbortsBeforeCommitAndReportsFileAndLineWithoutLeakingValue() throws Exception {
        Path blocked = writeBlockedHashes();
        Path offending = repoRoot.resolve("src/leaky/Leaky.java");
        Files.createDirectories(offending.getParent());
        Files.writeString(offending,
                "package leaky;\n\nclass Leaky {\n    String id = \"" + LEAKED_TOKEN + "\";\n}\n",
                StandardCharsets.UTF_8);

        Path commitMarker = repoRoot.resolve("commit-executed.marker");

        GuardResult result = runGuard(blocked, repoRoot);

        assertEquals(1, result.exitCode(), "the run must abort with a failing exit code");
        assertFalse(Files.exists(commitMarker), "no commit may be executed after an aborted run");
        assertTrue(result.stdout().contains("Leaky.java"),
                "the operator must see the offending file name");
        assertTrue(result.stdout().contains(":4"),
                "the operator must see the offending line number");
        assertFalse(result.stdout().contains(LEAKED_TOKEN),
                "the blocked value itself must never be printed");
    }

    private Path writeBlockedHashes() throws IOException, NoSuchAlgorithmException {
        String digest = sha256Hex(SALT + LEAKED_TOKEN);
        Path blocked = repoRoot.resolve("blocked_hashes.json");
        Files.writeString(blocked,
                "{\"salt\":\"" + SALT + "\",\"hashes\":[\"" + digest + "\"]}",
                StandardCharsets.UTF_8);
        return blocked;
    }

    private GuardResult runGuard(Path blocked, Path scanRoot) throws IOException, InterruptedException {
        Path script = Path.of("scripts", "entity_leak_guard.py").toAbsolutePath();
        assertTrue(Files.exists(script), "entity_leak_guard.py must exist at " + script);

        ProcessBuilder builder = new ProcessBuilder(
                "python3", script.toString(),
                "--blocked", blocked.toString(),
                "--scan", scanRoot.toString());
        builder.directory(repoRoot.toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.waitFor();
        return new GuardResult(exit, output);
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private record GuardResult(int exitCode, String stdout) {
    }
}
