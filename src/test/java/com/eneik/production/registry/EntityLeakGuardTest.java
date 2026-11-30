package com.eneik.production.registry;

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
 * <p>No plaintext blocked name is committed anywhere: the blocked token is
 * synthesised at test runtime, hashed, and written into a temporary registry.
 * The guard is then driven against a seeded tree and must refuse (non-zero
 * exit) while its report names only the hash prefix and the file path.
 */
class EntityLeakGuardTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @Test
    void cleanTreePassesWithZeroMatches(@TempDir Path tempDir) throws Exception {
        Path root = Files.createDirectories(tempDir.resolve("clean"));
        Files.writeString(root.resolve("Clean.java"),
                "class Clean { String value = \"nothing-to-see\"; }\n",
                StandardCharsets.UTF_8);
        Path registry = writeRegistry(tempDir, List.of());

        GuardResult result = runGuard(root, registry);

        assertEquals(0, result.exitCode, "clean tree must pass the gate: " + result.output);
        assertTrue(result.output.contains("result: CLEAN"), result.output);
        assertTrue(result.output.contains("0 match") || result.output.contains("CLEAN"),
                result.output);
    }

    @Test
    void injectedBlockedTokenIsCaughtAndReportNamesOnlyHashAndPath(@TempDir Path tempDir)
            throws Exception {
        String blockedToken = "blocked" + Long.toHexString(System.nanoTime());
        String blockedHash = sha256Hex(blockedToken);

        Path root = Files.createDirectories(tempDir.resolve("leaking"));
        Path leakingFile = root.resolve("Leaking.java");
        Files.writeString(leakingFile,
                "class Leaking { String secret = \"" + blockedToken + "\"; }\n",
                StandardCharsets.UTF_8);
        Path registry = writeRegistry(tempDir, List.of(blockedHash));

        GuardResult result = runGuard(root, registry);

        assertNotEquals(0, result.exitCode, "injected leak must fail the gate: " + result.output);
        assertEquals(1, result.exitCode, "leak must exit 1 (not a usage error): " + result.output);
        assertTrue(result.output.contains("LEAK"), result.output);
        assertTrue(result.output.contains(leakingFile.toString()),
                "report must name the leaking file path: " + result.output);
        assertTrue(result.output.contains(blockedHash.substring(0, 12)),
                "report must name the hash prefix: " + result.output);
        assertFalse(result.output.contains(blockedToken),
                "report must never contain the plaintext blocked name: " + result.output);
    }

    @Test
    void registryRejectsPlaintextEntry(@TempDir Path tempDir) throws Exception {
        Path root = Files.createDirectories(tempDir.resolve("clean"));
        Files.writeString(root.resolve("Clean.java"), "class Clean {}\n", StandardCharsets.UTF_8);
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(registry,
                "{\"blocked_hashes\": [\"not-a-hash\"]}\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(root, registry);

        assertEquals(2, result.exitCode,
                "a registry that may contain plaintext must be a config error: " + result.output);
    }

    @Test
    void missingRegistryIsAConfigError(@TempDir Path tempDir) throws Exception {
        Path root = Files.createDirectories(tempDir.resolve("clean"));
        Files.writeString(root.resolve("Clean.java"), "class Clean {}\n", StandardCharsets.UTF_8);
        Path registry = tempDir.resolve("does-not-exist.json");

        GuardResult result = runGuard(root, registry);

        assertEquals(2, result.exitCode, result.output);
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private static Path writeRegistry(Path tempDir, List<String> hashes) throws IOException {
        Path registry = tempDir.resolve("blocked_hashes.json");
        StringBuilder json = new StringBuilder("{\"blocked_hashes\": [");
        for (int i = 0; i < hashes.size(); i++) {
            if (i > 0) {
                json.append(", ");
            }
            json.append('"').append(hashes.get(i)).append('"');
        }
        json.append("]}\n");
        Files.writeString(registry, json.toString(), StandardCharsets.UTF_8);
        return registry;
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }

    private static GuardResult runGuard(Path root, Path registry) throws Exception {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD_SCRIPT);
        command.add("--root");
        command.add(root.toString());
        command.add("--registry");
        command.add(registry.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish in time");
        }
        return new GuardResult(process.exitValue(), output);
    }

    private static final class GuardResult {
        private final int exitCode;
        private final String output;

        private GuardResult(int exitCode, String output) {
            this.exitCode = exitCode;
            this.output = output;
        }
    }
}
