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
 * Falsification tests for {@code scripts/entity_leak_guard.py}.
 *
 * <p>The guard is only proven when it is shown to fail on an injected leak.
 * Every test here seeds a defect and asserts the non-zero exit code and the
 * hash-only report shape. The blocked token is generated inside the test and
 * hashed at runtime, so no plaintext blocked name is ever committed to the
 * repository (Acceptance Criterion 4).</p>
 */
class EntityLeakGuardTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    @Test
    void injectedBlockedTokenProducesNonZeroExitAndHashOnlyReport() throws Exception {
        String blockedToken = "injected-blocked-token-" + System.nanoTime();
        String digest = sha256Hex(blockedToken);

        Path registry = writeRegistry(digest);
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path leakingFile = tree.resolve("Leaking.java");
        Files.write(
                leakingFile,
                ("class Leaking { String value = \"" + blockedToken + "\"; }\n")
                        .getBytes(StandardCharsets.UTF_8));

        ProcessResult result = runGuard(tree, registry, "--json");

        assertNotEquals(0, result.exitCode, "guard must fail on an injected leak");
        assertEquals(1, result.exitCode, "leak must map to exit code 1");
        assertTrue(result.stdout.contains("\"leaked\": true"), result.stdout);
        assertTrue(result.stdout.contains("hash_prefix"), result.stdout);
        assertTrue(result.stdout.contains(digest.substring(0, 12)), result.stdout);
        assertTrue(result.stdout.contains("Leaking.java"), result.stdout);
        assertFalse(
                result.stdout.contains(blockedToken),
                "report must never echo the plaintext blocked name");
    }

    @Test
    void cleanTreeProducesZeroExit() throws Exception {
        String digest = sha256Hex("a-token-that-is-not-present-" + System.nanoTime());
        Path registry = writeRegistry(digest);
        Path tree = Files.createDirectories(tempDir.resolve("clean"));
        Files.write(
                tree.resolve("Clean.java"),
                "class Clean { int value = 1; }\n".getBytes(StandardCharsets.UTF_8));

        ProcessResult result = runGuard(tree, registry, "--json");

        assertEquals(0, result.exitCode, result.stderr);
        assertTrue(result.stdout.contains("\"leaked\": false"), result.stdout);
    }

    @Test
    void registryRejectsPlaintextEntries() throws Exception {
        Path registry = tempDir.resolve("plaintext-registry.json");
        Files.write(
                registry,
                "{\"blocked_hashes\": [\"not-a-hash\"]}".getBytes(StandardCharsets.UTF_8));
        Path tree = Files.createDirectories(tempDir.resolve("plaintext-tree"));

        ProcessResult result = runGuard(tree, registry, "--json");

        assertEquals(2, result.exitCode, "malformed registry must map to exit code 2");
    }

    @Test
    void missingRegistryProducesConfigError() throws Exception {
        Path tree = Files.createDirectories(tempDir.resolve("missing-registry-tree"));
        Path registry = tempDir.resolve("does-not-exist.json");

        ProcessResult result = runGuard(tree, registry, "--json");

        assertEquals(2, result.exitCode);
    }

    @Test
    void reportNamesOnlyHashAndPath() throws Exception {
        String blockedToken = "secret-name-" + System.nanoTime();
        String digest = sha256Hex(blockedToken);
        Path registry = writeRegistry(digest);
        Path tree = Files.createDirectories(tempDir.resolve("shape-tree"));
        Files.write(
                tree.resolve("Config.yaml"),
                ("name: " + blockedToken + "\n").getBytes(StandardCharsets.UTF_8));

        ProcessResult result = runGuard(tree, registry, "--json");

        assertEquals(1, result.exitCode);
        assertTrue(result.stdout.contains("\"path\""), result.stdout);
        assertTrue(result.stdout.contains("\"line\""), result.stdout);
        assertTrue(result.stdout.contains("\"hash_prefix\""), result.stdout);
        assertFalse(result.stdout.contains(blockedToken), result.stdout);
    }

    private Path writeRegistry(String digest) throws IOException {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.write(
                registry,
                ("{\"blocked_hashes\": [\"" + digest + "\"]}")
                        .getBytes(StandardCharsets.UTF_8));
        return registry;
    }

    private ProcessResult runGuard(Path root, Path registry, String... extraArgs)
            throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD_SCRIPT);
        command.add("--root");
        command.add(root.toString());
        command.add("--registry");
        command.add(registry.toString());
        for (String arg : extraArgs) {
            command.add(arg);
        }

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(Path.of("").toAbsolutePath().toFile());
        builder.redirectErrorStream(false);
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish in 60s");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new ProcessResult(process.exitValue(), stdout, stderr);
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
        } catch (NoSuchAlgorithmException exc) {
            throw new IllegalStateException("SHA-256 unavailable", exc);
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
