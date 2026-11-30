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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the blind SHA-256 leak guard.
 *
 * <p>The guard is only proven useful if it fails when it must. These tests
 * seed a temporary tree with a token whose digest is registered as blocked and
 * assert the guard reports a leak and exits non-zero. The plaintext token is
 * generated inside the test and never committed to the repository, so no test
 * depends on a blocked name existing in the tree.
 */
class EntityLeakGuardFalsificationTest {

    private static final Path GUARD = Path.of("scripts", "entity_leak_guard.py");

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsetsHolder.UTF_8));
            StringBuilder builder = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                builder.append(Character.forDigit((b >> 4) & 0xF, 16));
                builder.append(Character.forDigit(b & 0xF, 16));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 must be available", failure);
        }
    }

    /** Holder so the test does not depend on a mutable static charset. */
    private static final class StandardCharsetsHolder {
        private static final java.nio.charset.Charset UTF_8 = java.nio.charset.StandardCharsets.UTF_8;
    }

    private static Path writeRegistry(Path dir, String digest) throws IOException {
        Path registry = dir.resolve("blocked_hashes.json");
        Files.writeString(registry,
                "{\"blocked_hashes\":[\"" + digest + "\"]}",
                StandardCharsetsHolder.UTF_8);
        return registry;
    }

    private static int runGuard(Path root, Path registry, Path output) throws Exception {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD.toString());
        command.add("--root");
        command.add(root.toString());
        command.add("--registry");
        command.add(registry.toString());
        command.add("--json");

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        builder.redirectOutput(output.toFile());
        Process process = builder.start();
        if (!process.waitFor(120, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException("leak guard did not finish within 120s");
        }
        return process.exitValue();
    }

    @Test
    void injectedBlockedTokenProducesNonZeroExitAndHashOnlyReport(@TempDir Path tempDir) throws Exception {
        String secret = "injected-blocked-token-" + System.nanoTime();
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("leak.txt"), "prefix " + secret + " suffix\n",
                StandardCharsetsHolder.UTF_8);

        Path registry = writeRegistry(tempDir, sha256Hex(secret));
        Path output = tempDir.resolve("report.json");

        int exitCode = runGuard(tree, registry, output);

        assertNotEquals(0, exitCode, "guard must exit non-zero when a blocked token is present");

        String report = Files.readString(output, StandardCharsetsHolder.UTF_8);
        assertTrue(report.contains("\"leaked\": true"),
                "report must record the leak, got: " + report);
        assertTrue(report.contains("leak.txt"),
                "report must name the offending file path, got: " + report);
        assertTrue(report.contains("hash_prefix"),
                "report must name the hash prefix, got: " + report);
        assertFalse(report.contains(secret),
                "report must never contain the plaintext blocked name");
    }

    @Test
    void cleanTreeProducesZeroExit(@TempDir Path tempDir) throws Exception {
        String secret = "absent-blocked-token-" + System.nanoTime();
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("clean.txt"), "nothing to see here\n",
                StandardCharsetsHolder.UTF_8);

        Path registry = writeRegistry(tempDir, sha256Hex(secret));
        Path output = tempDir.resolve("report.json");

        int exitCode = runGuard(tree, registry, output);

        assertEquals(0, exitCode, "guard must exit zero on a clean tree");
        String report = Files.readString(output, StandardCharsetsHolder.UTF_8);
        assertTrue(report.contains("\"leaked\": false"),
                "report must record a clean result, got: " + report);
    }

    @Test
    void registryRejectsPlaintextEntry(@TempDir Path tempDir) throws Exception {
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("clean.txt"), "nothing here\n", StandardCharsetsHolder.UTF_8);

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(registry, "{\"blocked_hashes\":[\"a-plaintext-name\"]}",
                StandardCharsetsHolder.UTF_8);
        Path output = tempDir.resolve("report.json");

        int exitCode = runGuard(tree, registry, output);

        assertEquals(2, exitCode,
                "a registry containing a non-digest entry must be a usage/config error");
    }
}
