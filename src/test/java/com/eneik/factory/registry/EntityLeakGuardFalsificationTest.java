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
 * <p>These tests deliberately seed a leaking tree and assert the guard refuses
 * it. The blocked token is generated at test time and only its SHA-256 digest
 * is written to the registry, so no plaintext blocked name ever exists inside
 * the repository.
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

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
            throw new IllegalStateException(failure);
        }
    }

    private Path writeRegistry(List<String> digests) throws IOException {
        Path registry = tempDir.resolve("blocked_hashes.json");
        StringBuilder json = new StringBuilder("{\"blocked_hashes\": [");
        for (int i = 0; i < digests.size(); i++) {
            if (i > 0) {
                json.append(", ");
            }
            json.append('"').append(digests.get(i)).append('"');
        }
        json.append("]}");
        Files.writeString(registry, json.toString(), StandardCharsets.UTF_8);
        return registry;
    }

    private int runGuard(Path root, Path registry) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD);
        command.add("--root");
        command.add(root.toString());
        command.add("--registry");
        command.add(registry.toString());
        command.add("--quiet");
        Process process = new ProcessBuilder(command)
                .directory(Path.of("").toAbsolutePath().toFile())
                .redirectErrorStream(true)
                .start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "guard must terminate within the timeout");
        return process.exitValue();
    }

    @Test
    void injectedBlockedTokenIsCaughtAndReturnsNonZero() throws Exception {
        String blockedToken = "leaktoken" + Long.toHexString(System.nanoTime());
        Path registry = writeRegistry(List.of(sha256Hex(blockedToken)));

        Path tree = tempDir.resolve("tree");
        Files.createDirectories(tree);
        Files.writeString(tree.resolve("leak.txt"),
                "harmless line\n" + blockedToken + "\n", StandardCharsets.UTF_8);

        int exitCode = runGuard(tree, registry);
        assertNotEquals(0, exitCode, "guard must return non-zero when a blocked token is present");
    }

    @Test
    void cleanTreeReturnsZero() throws Exception {
        String blockedToken = "leaktoken" + Long.toHexString(System.nanoTime());
        Path registry = writeRegistry(List.of(sha256Hex(blockedToken)));

        Path tree = tempDir.resolve("clean");
        Files.createDirectories(tree);
        Files.writeString(tree.resolve("clean.txt"),
                "nothing to see here\n", StandardCharsets.UTF_8);

        int exitCode = runGuard(tree, registry);
        assertEquals(0, exitCode, "guard must return zero on a clean tree");
    }

    @Test
    void registryRejectsPlaintextEntry() throws Exception {
        Path registry = tempDir.resolve("plaintext_registry.json");
        Files.writeString(registry,
                "{\"blocked_hashes\": [\"not-a-hash\"]}", StandardCharsets.UTF_8);

        Path tree = tempDir.resolve("tree");
        Files.createDirectories(tree);
        Files.writeString(tree.resolve("clean.txt"), "clean\n", StandardCharsets.UTF_8);

        int exitCode = runGuard(tree, registry);
        assertEquals(2, exitCode, "a registry containing plaintext must be a config error");
    }

    @Test
    void reportNamesOnlyHashAndPath() throws Exception {
        String blockedToken = "leaktoken" + Long.toHexString(System.nanoTime());
        String digest = sha256Hex(blockedToken);
        Path registry = writeRegistry(List.of(digest));

        Path tree = tempDir.resolve("tree");
        Files.createDirectories(tree);
        Path leakFile = tree.resolve("leak.txt");
        Files.writeString(leakFile, blockedToken + "\n", StandardCharsets.UTF_8);

        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD);
        command.add("--root");
        command.add(tree.toString());
        command.add("--registry");
        command.add(registry.toString());
        command.add("--json");
        Process process = new ProcessBuilder(command)
                .directory(Path.of("").toAbsolutePath().toFile())
                .redirectErrorStream(true)
                .start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "guard must terminate");

        assertFalse(output.contains(blockedToken),
                "report must never contain the plaintext blocked token");
        assertTrue(output.contains(digest.substring(0, 12)),
                "report must name the hash prefix");
        assertTrue(output.contains("leak.txt"),
                "report must name the file path");
    }
}
