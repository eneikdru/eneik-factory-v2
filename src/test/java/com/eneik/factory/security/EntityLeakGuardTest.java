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
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the blind SHA-256 leak guard.
 *
 * <p>The guard is a Python script; these tests exercise it as a black box so
 * the acceptance criteria are proven against the real entry point rather than
 * a re-implementation. The blocked token used here is synthetic and never
 * appears in the guard's own source, stdout or stderr.
 */
class EntityLeakGuardTest {

    private static final String SYNTHETIC_BLOCKED_TOKEN = "Zq7SyntheticBlockedToken9x";

    @Test
    void catchesInjectedBlockedTokenAndReportsOnlyPathLineAndHashPrefix(@TempDir Path tempDir)
            throws IOException, InterruptedException, NoSuchAlgorithmException {
        Path hashFile = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                hashFile,
                "{\"hashes\": [\"" + sha256Hex(SYNTHETIC_BLOCKED_TOKEN) + "\"]}",
                StandardCharsets.UTF_8);

        Path artefact = tempDir.resolve("leaky.txt");
        Files.writeString(
                artefact,
                "clean line\nthis line contains " + SYNTHETIC_BLOCKED_TOKEN + " inline\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(hashFile, artefact);

        assertEquals(1, result.exitCode, "guard must exit non-zero on a blocked hash");
        assertTrue(result.stderr.contains("leaky.txt:2:"), "report must name file and line");
        assertTrue(
                result.stderr.contains(sha256Hex(SYNTHETIC_BLOCKED_TOKEN).substring(0, 12)),
                "report must include the hash prefix");
        assertFalse(
                result.stderr.contains(SYNTHETIC_BLOCKED_TOKEN),
                "report must never print the plaintext blocked name");
        assertFalse(
                result.stdout.contains(SYNTHETIC_BLOCKED_TOKEN),
                "stdout must never print the plaintext blocked name");
    }

    @Test
    void cleanTreeExitsZeroAndReportsCounts(@TempDir Path tempDir)
            throws IOException, InterruptedException, NoSuchAlgorithmException {
        Path hashFile = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                hashFile,
                "{\"hashes\": [\"" + sha256Hex(SYNTHETIC_BLOCKED_TOKEN) + "\"]}",
                StandardCharsets.UTF_8);

        Path artefact = tempDir.resolve("clean.txt");
        Files.writeString(artefact, "nothing to see here\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(hashFile, artefact);

        assertEquals(0, result.exitCode, "guard must exit zero on a clean tree");
        assertTrue(result.stdout.contains("clean"), "clean report must say clean");
        assertTrue(result.stdout.contains("files scanned"), "clean report must state file count");
        assertTrue(result.stdout.contains("hashes compared"), "clean report must state hash count");
        assertFalse(
                result.stdout.contains(SYNTHETIC_BLOCKED_TOKEN),
                "stdout must never print the plaintext blocked name");
    }

    @Test
    void guardSourceContainsNoPlaintextBlockedName() throws IOException {
        Path guardSource = Path.of("scripts", "entity_leak_guard.py");
        assertTrue(Files.exists(guardSource), "guard source must exist");
        String source = Files.readString(guardSource, StandardCharsets.UTF_8);
        assertFalse(
                source.contains(SYNTHETIC_BLOCKED_TOKEN),
                "guard source must never embed a plaintext blocked name");
    }

    private static ProcessResult runGuard(Path hashFile, Path artefact)
            throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                "scripts/entity_leak_guard.py",
                "--hashes",
                hashFile.toAbsolutePath().toString(),
                "--root",
                artefact.toAbsolutePath().toString());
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
