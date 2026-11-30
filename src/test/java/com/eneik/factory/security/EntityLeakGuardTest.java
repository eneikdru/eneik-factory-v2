package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the blind SHA-256 leak guard.
 *
 * <p>These tests prove the guard catches an injected blocked hash token and
 * returns non-zero, and that its output never contains a plaintext blocked
 * name. The guard is exercised as a subprocess so the assertions cover the
 * real exit code and stdout, not a re-implementation.
 */
class EntityLeakGuardTest {

    private static final String INJECTED_NAME = "ZephyrQuasarBlockedToken";

    @TempDir
    Path tempDir;

    @Test
    void injectedBlockedTokenFailsWithHashOnlyReport() throws Exception {
        String digest = sha256Hex(INJECTED_NAME);
        Path blockedFile = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedFile,
                "{\"hashes\": [\"" + digest + "\"]}",
                StandardCharsets.UTF_8);

        Path artefact = tempDir.resolve("leaked.log");
        Files.writeString(
                artefact,
                "line one is clean\nthis line mentions " + INJECTED_NAME + "\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(blockedFile, artefact);

        assertEquals(1, result.exitCode, "guard must exit non-zero on a match");
        assertTrue(
                result.stdout.contains(artefact.toString()),
                "report must include the file path");
        assertTrue(result.stdout.contains(":2"), "report must include the line number");
        assertTrue(
                result.stdout.contains(digest.substring(0, 12)),
                "report must include the hash prefix");
        assertFalse(
                result.stdout.contains(INJECTED_NAME),
                "report must never contain the plaintext blocked name");
        assertFalse(
                result.stderr.contains(INJECTED_NAME),
                "stderr must never contain the plaintext blocked name");
    }

    @Test
    void cleanTreeExitsZeroAndReportsCounts() throws Exception {
        String digest = sha256Hex(INJECTED_NAME);
        Path blockedFile = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedFile,
                "{\"hashes\": [\"" + digest + "\"]}",
                StandardCharsets.UTF_8);

        Path clean = tempDir.resolve("clean.txt");
        Files.writeString(clean, "nothing to see here\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(blockedFile, clean);

        assertEquals(0, result.exitCode, "guard must exit zero on a clean tree");
        assertTrue(
                result.stdout.contains("files_scanned="),
                "report must state how many files were compared");
        assertTrue(
                result.stdout.contains("hashes_compared="),
                "report must state how many hashes were compared");
        assertNotEquals(
                -1,
                result.stdout.indexOf("files_scanned=1"),
                "exactly one file should be scanned");
    }

    @Test
    void guardSourceContainsNoPlaintextBlockedName() throws Exception {
        Path guardSource = Path.of("scripts", "entity_leak_guard.py");
        assertTrue(Files.exists(guardSource), "guard source must exist");
        String source = Files.readString(guardSource, StandardCharsets.UTF_8);
        assertFalse(
                source.contains(INJECTED_NAME),
                "guard source must never embed a plaintext blocked name");
    }

    private GuardResult runGuard(Path blockedFile, Path root) throws Exception {
        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                "scripts/entity_leak_guard.py",
                "--blocked-hashes",
                blockedFile.toString(),
                root.toString());
        builder.redirectErrorStream(false);
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "guard process must finish within the timeout");
        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private record GuardResult(int exitCode, String stdout, String stderr) {}
}
