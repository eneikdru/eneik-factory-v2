package com.eneik.security;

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
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for {@code scripts/entity_leak_guard.py}.
 *
 * <p>The guard is driven as a real subprocess against a seeded leaking tree.
 * The assertion is the process exit code and the report shape, never a mock:
 * a guard that only passes on a clean tree has not been proven to catch a
 * leak. The blocked name is generated inside the test and only its SHA-256
 * digest is written to the registry, so no plaintext blocked name exists in
 * the repository.
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD = "scripts/entity_leak_guard.py";

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static Path guardScript() {
        Path script = Path.of(GUARD).toAbsolutePath().normalize();
        Assumptions.assumeTrue(Files.isRegularFile(script),
                "entity_leak_guard.py must exist for the guard tests to run");
        return script;
    }

    private static Path pythonExecutable() {
        for (String candidate : new String[] {"python3", "python"}) {
            try {
                Process probe = new ProcessBuilder(candidate, "--version")
                        .redirectErrorStream(true)
                        .start();
                if (probe.waitFor(10, TimeUnit.SECONDS) && probe.exitValue() == 0) {
                    return Path.of(candidate);
                }
            } catch (IOException | InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        Assumptions.assumeTrue(false, "a Python interpreter is required for the guard tests");
        return null;
    }

    private static int runGuard(Path python, Path script, Path root, Path registry, List<String> output)
            throws IOException, InterruptedException {
        Process process = new ProcessBuilder(
                python.toString(),
                script.toString(),
                "--root", root.toString(),
                "--registry", registry.toString())
                .redirectErrorStream(true)
                .start();
        String text = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
        }
        output.add(text);
        return finished ? process.exitValue() : -1;
    }

    private static Path writeRegistry(Path dir, String digest) throws IOException {
        Path registry = dir.resolve("blocked_hashes.json");
        Files.writeString(registry,
                "{\"blocked_hashes\": [\"" + digest + "\"]}",
                StandardCharsets.UTF_8);
        return registry;
    }

    @Test
    void cleanTreePassesWithZeroExitCode(@TempDir Path tempDir) throws Exception {
        Path python = pythonExecutable();
        Path script = guardScript();

        Path root = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(root.resolve("clean.py"), "print('hello world')\n", StandardCharsets.UTF_8);
        Path registry = writeRegistry(tempDir, sha256Hex("a-name-that-is-not-present"));

        List<String> output = new ArrayList<>();
        int exit = runGuard(python, script, root, registry, output);

        assertEquals(0, exit, "a clean tree must pass the gate: " + output);
        assertTrue(output.get(0).contains("result: CLEAN"),
                "the report must state CLEAN on a clean tree");
    }

    @Test
    void injectedBlockedTokenFailsWithNonZeroExitCode(@TempDir Path tempDir) throws Exception {
        Path python = pythonExecutable();
        Path script = guardScript();

        String blockedName = "injectedblockedtoken" + System.nanoTime();
        Path root = Files.createDirectories(tempDir.resolve("tree"));
        Path leaking = root.resolve("leaking.py");
        Files.writeString(leaking, "value = '" + blockedName + "'\n", StandardCharsets.UTF_8);
        Path registry = writeRegistry(tempDir, sha256Hex(blockedName));

        List<String> output = new ArrayList<>();
        int exit = runGuard(python, script, root, registry, output);

        assertNotEquals(0, exit, "an injected blocked token must fail the gate: " + output);
        String report = output.get(0);
        assertTrue(report.contains("LEAK"), "the report must name a leak: " + report);
        assertTrue(report.contains("leaking.py"), "the report must name the leaking file path: " + report);
        assertTrue(report.contains("hash_prefix="), "the report must name the hash prefix: " + report);
        assertFalse(report.contains(blockedName),
                "the report must never print the plaintext blocked name: " + report);
    }

    @Test
    void registryRejectsPlaintextEntry(@TempDir Path tempDir) throws Exception {
        Path python = pythonExecutable();
        Path script = guardScript();

        Path root = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(root.resolve("clean.py"), "print('hello')\n", StandardCharsets.UTF_8);
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(registry,
                "{\"blocked_hashes\": [\"not-a-sha256-digest\"]}",
                StandardCharsets.UTF_8);

        List<String> output = new ArrayList<>();
        int exit = runGuard(python, script, root, registry, output);

        assertEquals(2, exit, "a registry holding plaintext must be a config error: " + output);
    }
}
