package com.eneik.factory.registry;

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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the blind SHA-256 leak guard.
 *
 * <p>Each test injects a defect on purpose and asserts that the guard fails
 * when it must. A guard that only passes on a clean tree is not proven; these
 * tests prove the failure path.</p>
 *
 * <p>The blocked token used here is generated at test time and hashed in
 * memory, so no plaintext blocked name is ever committed to the repository.</p>
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    @Test
    void injectedBlockedTokenProducesNonZeroExitAndHashOnlyReport() throws Exception {
        String blockedToken = "injected-blocked-token-" + System.nanoTime();
        String digest = sha256Hex(blockedToken);

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + digest + "\"]}",
                StandardCharsets.UTF_8);

        Path leakingFile = tempDir.resolve("leaking.java");
        Files.writeString(
                leakingFile,
                "class Leaking { String value = \"" + blockedToken + "\"; }\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, registry);

        assertEquals(1, result.exitCode, "guard must fail when a blocked token is present");
        assertTrue(result.stdout.contains("LEAK"), "report must name the leak");
        assertTrue(
                result.stdout.contains(digest.substring(0, 12)),
                "report must include the hash prefix");
        assertTrue(
                result.stdout.contains("leaking.java"),
                "report must include the offending file path");
        assertFalse(
                result.stdout.contains(blockedToken),
                "report must never print the plaintext blocked token");
    }

    @Test
    void cleanTreePassesWithZeroExitCode() throws Exception {
        String digest = sha256Hex("a-token-that-is-not-present-" + System.nanoTime());

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + digest + "\"]}",
                StandardCharsets.UTF_8);

        Path cleanFile = tempDir.resolve("clean.java");
        Files.writeString(cleanFile, "class Clean {}\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, registry);

        assertEquals(0, result.exitCode, "clean tree must pass the gate");
        assertTrue(result.stdout.contains("result: CLEAN"), "report must state CLEAN");
    }

    @Test
    void malformedRegistryIsRejectedWithConfigErrorExitCode() throws Exception {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"this-is-not-a-sha256-digest\"]}",
                StandardCharsets.UTF_8);

        Path cleanFile = tempDir.resolve("clean.java");
        Files.writeString(cleanFile, "class Clean {}\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, registry);

        assertEquals(2, result.exitCode, "a registry holding plaintext must be refused");
        assertNotEquals(0, result.exitCode);
    }

    @Test
    void missingRegistryIsRejectedWithConfigErrorExitCode() throws Exception {
        Path missing = tempDir.resolve("does-not-exist.json");
        Path cleanFile = tempDir.resolve("clean.java");
        Files.writeString(cleanFile, "class Clean {}\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, missing);

        assertEquals(2, result.exitCode, "a missing registry must be a config error");
    }

    private GuardResult runGuard(Path root, Path registry) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD);
        command.add("--root");
        command.add(root.toString());
        command.add("--registry");
        command.add(registry.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(Path.of("").toAbsolutePath().toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("leak guard did not finish within 60s");
        }
        return new GuardResult(process.exitValue(), output);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                builder.append(String.format("%02x", b));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 unavailable", failure);
        }
    }

    private static final class GuardResult {
        private final int exitCode;
        private final String stdout;

        private GuardResult(int exitCode, String stdout) {
            this.exitCode = exitCode;
            this.stdout = stdout;
        }
    }
}
