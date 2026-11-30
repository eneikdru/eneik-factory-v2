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
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies the blind SHA-256 leak guard script end to end: it must detect an
 * injected blocked token, exit non-zero, and never print the plaintext token.
 */
class EntityLeakGuardScriptTest {

    private static final String SCRIPT = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    @Test
    void detectsInjectedBlockedTokenWithoutPrintingIt() throws Exception {
        String blockedName = "injected-blocked-token";
        String digest = sha256Hex(blockedName);

        Path blockedFile = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedFile,
                "{\"hashes\": [\"" + digest + "\"]}",
                StandardCharsets.UTF_8);

        Path surface = tempDir.resolve("surface");
        Files.createDirectories(surface);
        Path artefact = surface.resolve("artefact.txt");
        Files.writeString(
                artefact,
                "clean line\n" + blockedName + "\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(blockedFile, surface);

        assertEquals(1, result.exitCode, "guard must exit non-zero on a blocked hash");
        assertTrue(result.stdout.contains("LEAK"), "guard must report the leak");
        assertTrue(result.stdout.contains(artefact.toString()), "guard must report the file path");
        assertTrue(result.stdout.contains(":2"), "guard must report the line number");
        assertTrue(
                result.stdout.contains(digest.substring(0, 12)),
                "guard must report the hash prefix");
        assertFalse(
                result.stdout.contains(blockedName),
                "guard must never print the plaintext blocked name");
        assertFalse(
                result.stderr.contains(blockedName),
                "guard must never print the plaintext blocked name");
    }

    @Test
    void cleanTreeExitsZeroAndReportsCounts() throws Exception {
        Path blockedFile = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedFile, "{\"hashes\": []}", StandardCharsets.UTF_8);

        Path surface = tempDir.resolve("surface");
        Files.createDirectories(surface);
        Files.writeString(
                surface.resolve("clean.txt"),
                "nothing to see here\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(blockedFile, surface);

        assertEquals(0, result.exitCode, "guard must exit zero on a clean tree");
        assertTrue(result.stdout.contains("file(s) scanned"), "guard must report files scanned");
        assertTrue(result.stdout.contains("hash(es) compared"), "guard must report hashes compared");
    }

    private ProcessResult runGuard(Path blockedFile, Path surface) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(
                List.of(
                        "python3",
                        SCRIPT,
                        "--blocked-hashes",
                        blockedFile.toString(),
                        "--surface",
                        surface.toString()));
        builder.redirectErrorStream(false);
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "guard must terminate");
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            builder.append(String.format("%02x", b));
        }
        return builder.toString();
    }

    private record ProcessResult(int exitCode, String stdout, String stderr) {}
}
