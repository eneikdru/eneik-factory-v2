package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the blind SHA-256 entity leak guard.
 *
 * <p>These tests drive {@code scripts/entity_leak_guard.py} as a subprocess
 * against temporary fixture trees. The blocked token is generated inside the
 * test and written only to a temporary directory, so no plaintext blocked name
 * ever exists inside the repository (acceptance criterion).
 *
 * <p>Each test asserts the exit code, which is the gate: 0 = clean,
 * 1 = leak found, 2 = usage/config error.
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    @Test
    void injectedBlockedTokenProducesNonZeroExitAndHashOnlyReport() throws Exception {
        String blockedToken = "injected-blocked-token-" + System.nanoTime();
        String digest = sha256Hex(blockedToken);

        Path registry = writeRegistry(digest);
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path leakingFile = tree.resolve("leaking.java");
        Files.write(
                leakingFile,
                ("class Leaking { String value = \"" + blockedToken + "\"; }\n")
                        .getBytes(StandardCharsets.UTF_8));

        GuardResult result = runGuard(tree, registry);

        assertEquals(1, result.exitCode, "guard must exit non-zero when a blocked token is present");
        assertTrue(result.stdout.contains("LEAK"), "report must name the leak");
        assertTrue(
                result.stdout.contains(digest.substring(0, 12)),
                "report must include the hash prefix");
        assertTrue(
                result.stdout.contains(leakingFile.toString()),
                "report must include the leaking file path");
        assertFalse(
                result.stdout.contains(blockedToken),
                "report must never contain the plaintext blocked token");
    }

    @Test
    void cleanTreeProducesZeroExit() throws Exception {
        String blockedToken = "injected-blocked-token-" + System.nanoTime();
        String digest = sha256Hex(blockedToken);

        Path registry = writeRegistry(digest);
        Path tree = Files.createDirectories(tempDir.resolve("clean-tree"));
        Files.write(
                tree.resolve("clean.java"),
                "class Clean { int value = 42; }\n".getBytes(StandardCharsets.UTF_8));

        GuardResult result = runGuard(tree, registry);

        assertEquals(0, result.exitCode, "guard must exit zero on a clean tree");
        assertTrue(result.stdout.contains("CLEAN"), "report must state CLEAN");
        assertFalse(result.stdout.contains(blockedToken), "report must never contain plaintext");
    }

    @Test
    void emptyRegistryNeverReportsLeak() throws Exception {
        Path registry = writeRegistry();
        Path tree = Files.createDirectories(tempDir.resolve("empty-registry-tree"));
        Files.write(
                tree.resolve("anything.md"),
                "some ordinary documentation text\n".getBytes(StandardCharsets.UTF_8));

        GuardResult result = runGuard(tree, registry);

        assertEquals(0, result.exitCode);
        assertTrue(result.stdout.contains("CLEAN"));
    }

    @Test
    void plaintextEntryInRegistryIsRejectedWithConfigError() throws Exception {
        Path registry = tempDir.resolve("bad-registry.json");
        Files.write(
                registry,
                "{\"blocked_hashes\": [\"not-a-hash\"]}".getBytes(StandardCharsets.UTF_8));
        Path tree = Files.createDirectories(tempDir.resolve("bad-registry-tree"));

        GuardResult result = runGuard(tree, registry);

        assertEquals(2, result.exitCode, "a registry containing plaintext must be a config error");
        assertNotEquals(0, result.exitCode);
    }

    @Test
    void missingRegistryIsRejectedWithConfigError() throws Exception {
        Path registry = tempDir.resolve("does-not-exist.json");
        Path tree = Files.createDirectories(tempDir.resolve("missing-registry-tree"));

        GuardResult result = runGuard(tree, registry);

        assertEquals(2, result.exitCode);
    }

    @Test
    void jsonReportCarriesNoPlaintext() throws Exception {
        String blockedToken = "injected-blocked-token-" + System.nanoTime();
        String digest = sha256Hex(blockedToken);

        Path registry = writeRegistry(digest);
        Path tree = Files.createDirectories(tempDir.resolve("json-tree"));
        Files.write(
                tree.resolve("leak.py"),
                ("VALUE = \"" + blockedToken + "\"\n").getBytes(StandardCharsets.UTF_8));

        GuardResult result = runGuard(tree, registry, "--json");

        assertEquals(1, result.exitCode);
        assertTrue(result.stdout.contains("\"leaked\": true"));
        assertTrue(result.stdout.contains(digest.substring(0, 12)));
        assertFalse(result.stdout.contains(blockedToken));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private Path writeRegistry(String... digests) throws IOException {
        StringBuilder json = new StringBuilder("{\"blocked_hashes\": [");
        for (int i = 0; i < digests.length; i++) {
            if (i > 0) {
                json.append(", ");
            }
            json.append('"').append(digests[i]).append('"');
        }
        json.append("]}");
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.write(registry, json.toString().getBytes(StandardCharsets.UTF_8));
        return registry;
    }

    private GuardResult runGuard(Path tree, Path registry, String... extraArgs) throws Exception {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD_SCRIPT);
        command.add("--root");
        command.add(tree.toString());
        command.add("--registry");
        command.add(registry.toString());
        for (String arg : extraArgs) {
            command.add(arg);
        }

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(Path.of("").toAbsolutePath().toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();

        String output;
        try (InputStream stream = process.getInputStream()) {
            output = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new AssertionError("leak guard did not finish within 60s");
        }
        return new GuardResult(process.exitValue(), output);
    }

    private static String sha256Hex(String value) throws Exception {
        java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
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
