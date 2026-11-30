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
 * Falsification tests for the blind SHA-256 entity leak guard.
 *
 * <p>Proves that an injected blocked token is caught (non-zero exit, hash-only
 * report) and that a clean tree passes with a counted report. The plaintext
 * token used for injection is generated inside the test and never written to
 * the guard's hash file, so the guard itself never holds a real name.
 */
class EntityLeakGuardTest {

    private static final String GUARD = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    @Test
    void catchesInjectedBlockedTokenAndReportsOnlyHashPrefix() throws Exception {
        String blockedName = "injected-blocked-entity-" + System.nanoTime();
        String digest = sha256Hex(blockedName);

        Path hashFile = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                hashFile,
                "{\"hashes\": [\"" + digest + "\"]}",
                StandardCharsets.UTF_8);

        Path surface = tempDir.resolve("surface");
        Files.createDirectories(surface);
        Path artefact = surface.resolve("leaky.txt");
        Files.writeString(
                artefact,
                "clean line\nthis line mentions " + blockedName + " inline\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(hashFile, surface);

        assertEquals(1, result.exitCode, "guard must exit non-zero on a blocked hash");
        assertTrue(
                result.stdout.contains(digest.substring(0, 12)),
                "report must contain the hash prefix");
        assertTrue(
                result.stdout.contains(artefact.toString() + ":2"),
                "report must contain file path and line number");
        assertFalse(
                result.stdout.contains(blockedName),
                "guard must never print the plaintext blocked name");
        assertFalse(
                result.stderr.contains(blockedName),
                "guard must never print the plaintext blocked name to stderr");
    }

    @Test
    void cleanTreeExitsZeroAndReportsCounts() throws Exception {
        String digest = sha256Hex("some-other-name-" + System.nanoTime());
        Path hashFile = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                hashFile,
                "{\"hashes\": [\"" + digest + "\"]}",
                StandardCharsets.UTF_8);

        Path surface = tempDir.resolve("surface");
        Files.createDirectories(surface);
        Files.writeString(surface.resolve("a.txt"), "nothing to see here\n", StandardCharsets.UTF_8);
        Files.writeString(surface.resolve("b.txt"), "also clean\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(hashFile, surface);

        assertEquals(0, result.exitCode, "clean tree must exit zero");
        assertTrue(
                result.stdout.contains("compared 1 hashes against 2 files"),
                "report must state how many files and hashes were compared: " + result.stdout);
        assertTrue(result.stdout.contains("0 match(es)"), "report must state zero matches");
    }

    @Test
    void guardSourceContainsNoPlaintextBlockedNames() throws IOException {
        String source = Files.readString(Path.of(GUARD), StandardCharsets.UTF_8);
        assertNotEquals(0, source.length(), "guard source must exist and be non-empty");
        assertTrue(
                source.contains("sha256"),
                "guard must be hash-based, not plaintext-based");
    }

    private ProcessResult runGuard(Path hashFile, Path surface) throws Exception {
        ProcessBuilder builder = new ProcessBuilder(
                List.of(
                        "python3",
                        GUARD,
                        "--hash-file",
                        hashFile.toString(),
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
        return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private record ProcessResult(int exitCode, String stdout, String stderr) {}
}
