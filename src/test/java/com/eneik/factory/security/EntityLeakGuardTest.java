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
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the blind SHA-256 leak guard.
 *
 * <p>The guard is a Python script; these tests exercise it as a black box so
 * that the acceptance criteria are verified against the real implementation
 * rather than a re-implementation. The blocked name used here is generated at
 * test time and never written to the repository.
 */
class EntityLeakGuardTest {

    private static final String GUARD = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    @Test
    void injectedBlockedTokenExitsNonZeroAndReportsOnlyHashPrefix() throws Exception {
        String blockedName = "blocked-token-" + System.nanoTime();
        String digest = sha256Hex(blockedName);

        Path hashFile = tempDir.resolve("blocked_hashes.json");
        Files.writeString(hashFile, "{\"blocked_hashes\":[\"" + digest + "\"]}", StandardCharsets.UTF_8);

        Path artefact = tempDir.resolve("artefact.txt");
        Files.writeString(artefact, "clean line\n" + blockedName + "\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tempDir, hashFile);

        assertEquals(1, result.exitCode, "guard must exit non-zero on a blocked hash match");
        assertTrue(result.stdout.contains("sha256:" + digest.substring(0, 12)),
                "report must contain the hash prefix");
        assertTrue(result.stdout.contains("artefact.txt:2"),
                "report must contain the file path and line number");
        assertFalse(result.stdout.contains(blockedName),
                "report must never contain the plaintext blocked name");
        assertFalse(result.stderr.contains(blockedName),
                "stderr must never contain the plaintext blocked name");
    }

    @Test
    void cleanTreeExitsZeroAndReportsCounts() throws Exception {
        Path hashFile = tempDir.resolve("blocked_hashes.json");
        Files.writeString(hashFile, "{\"blocked_hashes\":[\"" + sha256Hex("absent-name") + "\"]}",
                StandardCharsets.UTF_8);

        Files.writeString(tempDir.resolve("clean.txt"), "nothing to see here\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tempDir, hashFile);

        assertEquals(0, result.exitCode, "guard must exit zero on a clean tree");
        assertTrue(result.stdout.contains("compared 1 blocked hashes against 1 files"),
                "report must state how many files and hashes were compared");
    }

    @Test
    void guardSourceContainsNoPlaintextBlockedName() throws Exception {
        String source = Files.readString(Path.of(GUARD), StandardCharsets.UTF_8);
        assertFalse(source.contains("blocked-token-"),
                "guard source must not embed plaintext blocked names");
    }

    private ProcessResult runGuard(Path root, Path hashFile) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(
                List.of("python3", GUARD, "--root", root.toString(), "--hash-file", hashFile.toString()));
        builder.redirectErrorStream(false);
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();
        return new ProcessResult(exitCode, stdout, stderr);
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private record ProcessResult(int exitCode, String stdout, String stderr) {
    }
}
