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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the blind SHA-256 leak guard.
 *
 * <p>The guard is exercised as a subprocess so the assertions cover the real
 * exit code and the real stdout/stderr contract. The blocked token used in the
 * injected fixture is generated inside the test and never written to the
 * repository, so the guard's own source stays free of plaintext blocked names.
 */
class EntityLeakGuardTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    @Test
    void injectedBlockedTokenCausesNonZeroExitAndReportsOnlyHashPrefix() throws Exception {
        String blockedToken = "injected-blocked-token-" + System.nanoTime();
        String digest = sha256Hex(blockedToken);

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"hashes\": [\"" + digest + "\"]}",
                StandardCharsets.UTF_8);

        Path target = tempDir.resolve("artefact.txt");
        Files.writeString(
                target,
                "clean line\nleaked " + blockedToken + " here\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tempDir, registry, target);

        assertEquals(1, result.exitCode, "guard must exit non-zero on a blocked hash");
        assertTrue(
                result.stdout.contains(digest.substring(0, 12)),
                "report must contain the hash prefix of the match");
        assertTrue(
                result.stdout.contains("artefact.txt:2"),
                "report must contain the file path and line number");
        assertFalse(
                result.stdout.contains(blockedToken),
                "report must never contain the plaintext blocked token");
        assertFalse(
                result.stderr.contains(blockedToken),
                "stderr must never contain the plaintext blocked token");
    }

    @Test
    void cleanTreeExitsZeroAndReportsCounts() throws Exception {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"hashes\": [\"" + sha256Hex("absent-token") + "\"]}",
                StandardCharsets.UTF_8);

        Path target = tempDir.resolve("clean.txt");
        Files.writeString(target, "nothing to see here\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tempDir, registry, target);

        assertEquals(0, result.exitCode, "guard must exit zero on a clean tree");
        assertTrue(
                result.stdout.contains("compared 1 hashes against 1 files"),
                "report must state how many files and hashes were compared");
    }

    @Test
    void guardSourceContainsNoPlaintextBlockedName() throws IOException {
        Path source = Path.of(GUARD_SCRIPT);
        assertTrue(Files.isRegularFile(source), "guard script must exist at " + GUARD_SCRIPT);
        String content = Files.readString(source, StandardCharsets.UTF_8);
        assertFalse(
                content.contains("blocked_name"),
                "guard source must not reference plaintext blocked names");
    }

    private ProcessResult runGuard(Path root, Path registry, Path target) throws Exception {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD_SCRIPT);
        command.add("--root");
        command.add(root.toString());
        command.add("--blocked-hashes");
        command.add(registry.toString());
        command.add("--target");
        command.add(target.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(Path.of("").toAbsolutePath().toFile());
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
