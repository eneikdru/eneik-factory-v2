package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end verification of the entity leak guard operator journey.
 *
 * <p>The guard is a standalone Python script ({@code scripts/entity_leak_guard.py}). This test
 * drives it as a real subprocess against a throwaway repository so that the assertion is made on
 * the actual process exit code and output, not on a mocked collaborator. That is the Tarski
 * requirement: the PASS status is true only if the guard really aborted the run.
 */
class EntityLeakGuardEndToEndTest {

    private static final String BLOCKED_TOKEN = "Zaphod-Beeblebrox-Seeded-Leak";

    @Test
    void abortsBeforeCommitAndReportsFileAndLineWithoutPrintingBlockedValue(@TempDir Path repo)
            throws Exception {
        Path script = locateGuardScript();
        Path blockedHashes = repo.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked\": [\"" + sha256Hex(BLOCKED_TOKEN) + "\"]}",
                StandardCharsets.UTF_8);

        Path leakingFile = repo.resolve("src/leaky.txt");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(
                leakingFile,
                "line one is clean\nline two contains " + BLOCKED_TOKEN + "\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(script, repo, blockedHashes);

        assertNotEquals(0, result.exitCode, "guard must abort the run on a leak");
        String combined = result.stdout + result.stderr;
        assertTrue(
                combined.contains("src/leaky.txt"),
                "operator must see the offending file, got: " + combined);
        assertTrue(
                combined.contains("2"),
                "operator must see the offending line number, got: " + combined);
        assertFalse(
                combined.contains(BLOCKED_TOKEN),
                "the blocked value must never be printed, got: " + combined);
    }

    @Test
    void allowsCleanRepository(@TempDir Path repo) throws Exception {
        Path script = locateGuardScript();
        Path blockedHashes = repo.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked\": [\"" + sha256Hex(BLOCKED_TOKEN) + "\"]}",
                StandardCharsets.UTF_8);

        Path cleanFile = repo.resolve("src/clean.txt");
        Files.createDirectories(cleanFile.getParent());
        Files.writeString(cleanFile, "nothing to see here\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(script, repo, blockedHashes);

        assertEquals(0, result.exitCode, "clean repository must be allowed: " + result.stderr);
    }

    private static ProcessResult runGuard(Path script, Path repo, Path blockedHashes)
            throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toAbsolutePath().toString());
        command.add("--root");
        command.add(repo.toAbsolutePath().toString());
        command.add("--blocked-hashes");
        command.add(blockedHashes.toAbsolutePath().toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(repo.toFile());
        builder.redirectErrorStream(false);
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    private static Path locateGuardScript() {
        Path direct = Path.of("scripts", "entity_leak_guard.py");
        if (Files.isRegularFile(direct)) {
            return direct;
        }
        Path parent = Path.of("..", "scripts", "entity_leak_guard.py");
        if (Files.isRegularFile(parent)) {
            return parent;
        }
        throw new IllegalStateException(
                "scripts/entity_leak_guard.py not found relative to " + Path.of("").toAbsolutePath());
    }

    private static String sha256Hex(String value) throws Exception {
        java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(hash.length * 2);
        for (byte b : hash) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private record ProcessResult(int exitCode, String stdout, String stderr) {}
}
