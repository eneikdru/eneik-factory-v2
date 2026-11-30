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
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the blind SHA-256 leak guard.
 *
 * <p>Every test here tries to make the guard fail when it must. The blocked token is generated at
 * runtime inside the test and only its SHA-256 digest is written to the temporary registry, so no
 * plaintext blocked name is ever committed to the repository. The guard is exercised through its
 * real command-line entry point, so the asserted exit code is the gate itself.
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    @Test
    void injectedBlockedTokenProducesNonZeroExitAndHashOnlyReport() throws Exception {
        String blockedToken = "blocked-token-" + System.nanoTime();
        Path registry = writeRegistry(sha256Hex(blockedToken));
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path leakingFile = tree.resolve("leaking.java");
        Files.writeString(
                leakingFile,
                "class Leaking { String value = \"" + blockedToken + "\"; }\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tree, registry);

        assertNotEquals(0, result.exitCode, "guard must refuse a tree containing a blocked token");
        assertEquals(1, result.exitCode, "a detected leak must exit with code 1");
        assertTrue(
                result.stdout.contains("LEAK DETECTED"),
                "report must announce the leak, was: " + result.stdout);
        assertTrue(
                result.stdout.contains("hash_prefix="),
                "report must name the hash prefix, was: " + result.stdout);
        assertTrue(
                result.stdout.contains("leaking.java"),
                "report must name the file path, was: " + result.stdout);
        assertFalse(
                result.stdout.contains(blockedToken),
                "report must never echo the plaintext blocked token");
    }

    @Test
    void cleanTreePassesWithZeroExitCode() throws Exception {
        String blockedToken = "blocked-token-" + System.nanoTime();
        Path registry = writeRegistry(sha256Hex(blockedToken));
        Path tree = Files.createDirectories(tempDir.resolve("clean-tree"));
        Files.writeString(
                tree.resolve("clean.java"),
                "class Clean { String value = \"nothing-to-see\"; }\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tree, registry);

        assertEquals(0, result.exitCode, "a clean tree must pass, was: " + result.stdout);
        assertTrue(result.stdout.contains("result: CLEAN"), "was: " + result.stdout);
    }

    @Test
    void registryContainingPlaintextIsRejectedAsConfigError() throws Exception {
        Path registry = tempDir.resolve("plaintext-registry.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"not-a-digest\"]}\n",
                StandardCharsets.UTF_8);
        Path tree = Files.createDirectories(tempDir.resolve("plaintext-tree"));
        Files.writeString(tree.resolve("a.java"), "class A {}\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tree, registry);

        assertEquals(2, result.exitCode, "a malformed registry must be a config error");
        assertTrue(
                result.stderr.contains("not a SHA-256 hex digest"),
                "was: " + result.stderr);
    }

    @Test
    void missingRegistryIsRejectedAsConfigError() throws Exception {
        Path tree = Files.createDirectories(tempDir.resolve("missing-registry-tree"));
        Files.writeString(tree.resolve("a.java"), "class A {}\n", StandardCharsets.UTF_8);
        Path absent = tempDir.resolve("does-not-exist.json");

        ProcessResult result = runGuard(tree, absent);

        assertEquals(2, result.exitCode, "a missing registry must be a config error");
    }

    private Path writeRegistry(String... digests) throws IOException {
        StringBuilder payload = new StringBuilder("{\"blocked_hashes\": [");
        for (int index = 0; index < digests.length; index++) {
            if (index > 0) {
                payload.append(", ");
            }
            payload.append('"').append(digests[index]).append('"');
        }
        payload.append("]}\n");
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(registry, payload.toString(), StandardCharsets.UTF_8);
        return registry;
    }

    private ProcessResult runGuard(Path root, Path registry) throws Exception {
        Path script = Path.of(GUARD_SCRIPT).toAbsolutePath().normalize();
        assertTrue(Files.isRegularFile(script), "guard script must exist at " + script);

        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toString());
        command.add("--root");
        command.add(root.toAbsolutePath().toString());
        command.add("--registry");
        command.add(registry.toAbsolutePath().toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(false);
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(
                process.waitFor(120, TimeUnit.SECONDS),
                "guard process did not finish within the timeout");
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(String.format(Locale.ROOT, "%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException exc) {
            throw new IllegalStateException("SHA-256 is required by the JVM", exc);
        }
    }

    private static final class ProcessResult {
        private final int exitCode;
        private final String stdout;
        private final String stderr;

        private ProcessResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }
}
