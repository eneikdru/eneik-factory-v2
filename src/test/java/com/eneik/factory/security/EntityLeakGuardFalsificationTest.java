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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for {@code scripts/entity_leak_guard.py}.
 *
 * <p>Every blocked token used here is generated at test time from a fixed
 * seed string and only its SHA-256 digest is written to disk. No plaintext
 * blocked name is ever committed to the repository, so the suite cannot
 * depend on one existing in the tree.
 *
 * <p>The guard's exit code is the gate: 0 = clean, 1 = leak, 2 = config error.
 * These tests assert the gate goes red when it must.
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    @Test
    void injectedBlockedTokenProducesNonZeroExitAndHashOnlyReport() throws Exception {
        String blockedToken = syntheticToken("injected-leak-token");
        Path registry = writeRegistry(List.of(sha256Hex(blockedToken)));
        Path tree = Files.createDirectories(tempDir.resolve("leaking-tree"));
        Path leakingFile = tree.resolve("leak.txt");
        Files.writeString(
                leakingFile,
                "harmless preamble\n" + blockedToken + "\nharmless epilogue\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(1, result.exitCode, "guard must exit non-zero on an injected leak");
        assertTrue(result.stdout.contains("LEAK"), "report must name the leak");
        assertTrue(
                result.stdout.contains(leakingFile.toString()),
                "report must name the leaking file path");
        assertTrue(
                result.stdout.contains(sha256Hex(blockedToken).substring(0, 12)),
                "report must name the hash prefix");
        assertFalse(
                result.stdout.contains(blockedToken),
                "report must never print the plaintext blocked token");
        assertFalse(
                result.stderr.contains(blockedToken),
                "stderr must never print the plaintext blocked token");
    }

    @Test
    void cleanTreeProducesZeroExit() throws Exception {
        String blockedToken = syntheticToken("absent-token");
        Path registry = writeRegistry(List.of(sha256Hex(blockedToken)));
        Path tree = Files.createDirectories(tempDir.resolve("clean-tree"));
        Files.writeString(tree.resolve("clean.txt"), "nothing to see here\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(0, result.exitCode, "guard must exit zero on a clean tree");
        assertTrue(result.stdout.contains("CLEAN"), "report must state CLEAN");
    }

    @Test
    void plaintextEntryInRegistryIsRejectedAsConfigError() throws Exception {
        Path registry = writeRegistry(List.of("this-is-a-plaintext-name-not-a-digest"));
        Path tree = Files.createDirectories(tempDir.resolve("any-tree"));
        Files.writeString(tree.resolve("any.txt"), "content\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(2, result.exitCode, "malformed registry must be a config error");
        assertTrue(
                result.stderr.contains("SHA-256"),
                "config error must explain the digest requirement");
    }

    @Test
    void missingRegistryIsRejectedAsConfigError() throws Exception {
        Path tree = Files.createDirectories(tempDir.resolve("any-tree-2"));
        Files.writeString(tree.resolve("any.txt"), "content\n", StandardCharsets.UTF_8);
        Path missing = tempDir.resolve("does-not-exist.json");

        GuardResult result = runGuard(tree, missing);

        assertEquals(2, result.exitCode, "missing registry must be a config error");
    }

    @Test
    void jsonReportCarriesNoPlaintext() throws Exception {
        String blockedToken = syntheticToken("json-leak-token");
        Path registry = writeRegistry(List.of(sha256Hex(blockedToken)));
        Path tree = Files.createDirectories(tempDir.resolve("json-tree"));
        Files.writeString(tree.resolve("leak.json"), "{\"v\": \"" + blockedToken + "\"}\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry, "--json");

        assertEquals(1, result.exitCode);
        assertTrue(result.stdout.contains("\"leaked\": true"));
        assertTrue(result.stdout.contains("hash_prefix"));
        assertFalse(result.stdout.contains(blockedToken));
    }

    @Test
    void differentTokensHashDifferently() {
        String a = syntheticToken("token-a");
        String b = syntheticToken("token-b");
        assertNotEquals(a, b);
        assertNotEquals(sha256Hex(a), sha256Hex(b));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static String syntheticToken(String seed) {
        return "SYNTHETIC_" + sha256Hex(seed).substring(0, 24).toUpperCase();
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
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private Path writeRegistry(List<String> digests) throws IOException {
        StringBuilder json = new StringBuilder("{\"blocked_hashes\": [");
        for (int i = 0; i < digests.size(); i++) {
            if (i > 0) {
                json.append(", ");
            }
            json.append('"').append(digests.get(i)).append('"');
        }
        json.append("]}");
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(registry, json.toString(), StandardCharsets.UTF_8);
        return registry;
    }

    private GuardResult runGuard(Path root, Path registry, String... extraArgs) throws Exception {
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
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    private record GuardResult(int exitCode, String stdout, String stderr) {}
}
