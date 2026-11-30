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
 * <p>The guard is invoked as a subprocess so the test asserts the real exit
 * code and the real stdout contract, not an in-process reimplementation.
 */
class EntityLeakGuardTest {

    private static final String GUARD = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    @Test
    void injectedBlockedTokenExitsNonZeroAndReportsOnlyHashPrefix() throws Exception {
        String blockedName = "InjectedBlockedName";
        String digest = sha256Hex(blockedName);
        Path hashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(hashes, "[\"" + digest + "\"]", StandardCharsets.UTF_8);

        Path artefact = tempDir.resolve("artefact.txt");
        Files.writeString(
                artefact,
                "clean line\nleaked " + blockedName + " here\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(hashes, artefact);

        assertEquals(1, result.exitCode, "guard must exit non-zero on a blocked hash");
        assertTrue(result.stdout.contains("LEAK"), "report must flag the leak");
        assertTrue(
                result.stdout.contains(digest.substring(0, 12)),
                "report must include the hash prefix");
        assertTrue(result.stdout.contains(":2"), "report must include the line number");
        assertFalse(
                result.stdout.contains(blockedName),
                "report must never print the plaintext blocked name");
    }

    @Test
    void cleanTreeExitsZeroAndReportsCounts() throws Exception {
        String digest = sha256Hex("SomeBlockedName");
        Path hashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(hashes, "[\"" + digest + "\"]", StandardCharsets.UTF_8);

        Path artefact = tempDir.resolve("clean.txt");
        Files.writeString(artefact, "nothing to see here\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(hashes, artefact);

        assertEquals(0, result.exitCode, "guard must exit zero on a clean tree");
        assertTrue(result.stdout.contains("files=1"), "report must state files scanned");
        assertTrue(
                result.stdout.contains("hashes_compared="),
                "report must state hashes compared");
    }

    @Test
    void guardSourceContainsNoPlaintextBlockedName() throws IOException {
        String source = Files.readString(Path.of(GUARD), StandardCharsets.UTF_8);
        assertFalse(
                source.contains("InjectedBlockedName"),
                "guard source must not embed a plaintext blocked name");
    }

    private ProcessResult runGuard(Path hashes, Path root) throws Exception {
        ProcessBuilder builder = new ProcessBuilder(
                "python3", GUARD, "--blocked-hashes", hashes.toString(), root.toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "guard must terminate");
        return new ProcessResult(process.exitValue(), output);
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private static final class ProcessResult {
        final int exitCode;
        final String stdout;

        ProcessResult(int exitCode, String stdout) {
            this.exitCode = exitCode;
            this.stdout = stdout;
        }
    }
}
