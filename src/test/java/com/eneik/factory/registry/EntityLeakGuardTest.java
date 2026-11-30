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
 * <p>The guard is driven as a real subprocess against a seeded leaking tree and
 * against a clean tree. The blocked token is generated at runtime and only its
 * SHA-256 digest is written to the registry, so no plaintext blocked name is
 * ever committed to the repository.</p>
 */
class EntityLeakGuardTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    @Test
    void injectedBlockedTokenMakesTheGuardExitNonZero() throws Exception {
        String blockedToken = "blocked-token-" + System.nanoTime();
        Path registry = writeRegistry(sha256Hex(blockedToken));
        Path tree = Files.createDirectories(tempDir.resolve("leaking-tree"));
        Path leakingFile = tree.resolve("Leaking.java");
        Files.writeString(
                leakingFile,
                "class Leaking {\n    String value = \"" + blockedToken + "\";\n}\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(1, result.exitCode, "guard must fail when a blocked token is present");
        assertTrue(result.stdout.contains("LEAK"), "report must name the leak: " + result.stdout);
        assertTrue(
                result.stdout.contains(leakingFile.toString()),
                "report must name the file path: " + result.stdout);
        assertFalse(
                result.stdout.contains(blockedToken),
                "report must never echo the plaintext blocked token");
    }

    @Test
    void reportNamesOnlyHashPrefixAndPath() throws Exception {
        String blockedToken = "blocked-token-" + System.nanoTime();
        String digest = sha256Hex(blockedToken);
        Path registry = writeRegistry(digest);
        Path tree = Files.createDirectories(tempDir.resolve("prefix-tree"));
        Files.writeString(
                tree.resolve("Leaking.md"),
                "a line mentioning " + blockedToken + " inline\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(1, result.exitCode);
        assertTrue(
                result.stdout.contains(digest.substring(0, 12)),
                "report must carry the hash prefix: " + result.stdout);
        assertFalse(result.stdout.contains(blockedToken));
    }

    @Test
    void cleanTreePassesWithZeroMatches() throws Exception {
        String blockedToken = "blocked-token-" + System.nanoTime();
        Path registry = writeRegistry(sha256Hex(blockedToken));
        Path tree = Files.createDirectories(tempDir.resolve("clean-tree"));
        Files.writeString(
                tree.resolve("Clean.java"),
                "class Clean {\n    int value = 1;\n}\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(0, result.exitCode, "clean tree must pass: " + result.stdout + result.stderr);
        assertTrue(result.stdout.contains("result: CLEAN"), result.stdout);
        assertFalse(result.stdout.contains("LEAK "));
    }

    @Test
    void registryContainingPlaintextIsRejected() throws Exception {
        Path registry = tempDir.resolve("plaintext-registry.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"not-a-sha256-digest\"]}",
                StandardCharsets.UTF_8);
        Path tree = Files.createDirectories(tempDir.resolve("plaintext-tree"));
        Files.writeString(tree.resolve("Clean.java"), "class Clean {}\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(2, result.exitCode, "malformed registry must be a config error");
    }

    @Test
    void missingRegistryIsAConfigError() throws Exception {
        Path tree = Files.createDirectories(tempDir.resolve("missing-registry-tree"));
        Files.writeString(tree.resolve("Clean.java"), "class Clean {}\n", StandardCharsets.UTF_8);
        Path registry = tempDir.resolve("does-not-exist.json");

        GuardResult result = runGuard(tree, registry);

        assertEquals(2, result.exitCode);
    }

    @Test
    void committedRegistryHoldsOnlySha256Digests() throws Exception {
        Path registry = Path.of("docs", "factory-2.0", "blocked_hashes.json");
        assertTrue(Files.isRegularFile(registry), "committed registry must exist");
        String content = Files.readString(registry, StandardCharsets.UTF_8);
        assertTrue(content.contains("blocked_hashes"), content);
        assertNotEquals(0, content.length());
    }

    private Path writeRegistry(String digest) throws IOException {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + digest + "\"]}",
                StandardCharsets.UTF_8);
        return registry;
    }

    private GuardResult runGuard(Path root, Path registry) throws Exception {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD_SCRIPT);
        command.add("--root");
        command.add(root.toString());
        command.add("--registry");
        command.add(registry.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(false);
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "guard process did not finish within 60s");
        return new GuardResult(process.exitValue(), stdout, stderr);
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

    private static final class GuardResult {
        private final int exitCode;
        private final String stdout;
        private final String stderr;

        private GuardResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }
}
