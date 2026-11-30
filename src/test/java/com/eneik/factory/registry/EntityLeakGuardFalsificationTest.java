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
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the blind SHA-256 leak guard
 * ({@code scripts/entity_leak_guard.py}).
 *
 * <p>These tests actively try to make the guard fail when it must
 * (BARCAN-TAG-06, Popper D008). They never rely on a plaintext blocked name
 * existing inside the repository: the blocked token is synthesised at test
 * time and only its SHA-256 digest is written to the temporary registry.</p>
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static Path repoRoot() {
        Path cwd = Path.of("").toAbsolutePath();
        Path candidate = cwd.resolve(GUARD_SCRIPT);
        if (Files.isRegularFile(candidate)) {
            return cwd;
        }
        Path parent = cwd.getParent();
        if (parent != null && Files.isRegularFile(parent.resolve(GUARD_SCRIPT))) {
            return parent;
        }
        throw new IllegalStateException(
                "cannot locate " + GUARD_SCRIPT + " from working directory " + cwd);
    }

    private static int runGuard(Path root, Path registry, Path workingDir)
            throws IOException, InterruptedException {
        Path script = repoRoot().resolve(GUARD_SCRIPT);
        ProcessBuilder pb = new ProcessBuilder(
                "python3",
                script.toString(),
                "--root", root.toString(),
                "--registry", registry.toString(),
                "--quiet");
        pb.directory(workingDir.toFile());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        process.getInputStream().readAllBytes();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "leak guard did not finish within 60s");
        return process.exitValue();
    }

    private static Path writeRegistry(Path dir, List<String> digests) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"blocked_hashes\": [");
        for (int i = 0; i < digests.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append('"').append(digests.get(i)).append('"');
        }
        sb.append("]}");
        Path registry = dir.resolve("blocked_hashes.json");
        Files.writeString(registry, sb.toString(), StandardCharsets.UTF_8);
        return registry;
    }

    @Test
    @DisplayName("injected blocked token makes the guard exit non-zero")
    void injectedBlockedTokenFailsTheGate(@TempDir Path tempDir) throws Exception {
        String syntheticToken = "SyntheticBlockedToken" + System.nanoTime();
        String digest = sha256Hex(syntheticToken);

        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(
                tree.resolve("leak.txt"),
                "prefix " + syntheticToken + " suffix\n",
                StandardCharsets.UTF_8);

        Path registry = writeRegistry(tempDir, List.of(digest));
        int exitCode = runGuard(tree, registry, tempDir);

        assertNotEquals(0, exitCode, "guard must fail when a blocked token is present");
        assertEquals(1, exitCode, "leak detection must use exit code 1");
    }

    @Test
    @DisplayName("clean tree passes the gate with exit code 0")
    void cleanTreePassesTheGate(@TempDir Path tempDir) throws Exception {
        String syntheticToken = "SyntheticBlockedToken" + System.nanoTime();
        String digest = sha256Hex(syntheticToken);

        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(
                tree.resolve("clean.txt"),
                "nothing sensitive here\n",
                StandardCharsets.UTF_8);

        Path registry = writeRegistry(tempDir, List.of(digest));
        int exitCode = runGuard(tree, registry, tempDir);

        assertEquals(0, exitCode, "clean tree must pass with exit code 0");
    }

    @Test
    @DisplayName("registry loader refuses a plaintext entry")
    void registryLoaderRefusesPlaintextEntry(@TempDir Path tempDir) throws Exception {
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("clean.txt"), "clean\n", StandardCharsets.UTF_8);

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"not-a-hash\"]}",
                StandardCharsets.UTF_8);

        int exitCode = runGuard(tree, registry, tempDir);
        assertEquals(2, exitCode, "malformed registry must be a usage/config error (exit 2)");
    }

    @Test
    @DisplayName("missing registry is a usage/config error, not a silent pass")
    void missingRegistryIsConfigError(@TempDir Path tempDir) throws Exception {
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("clean.txt"), "clean\n", StandardCharsets.UTF_8);

        Path missing = tempDir.resolve("does-not-exist.json");
        int exitCode = runGuard(tree, missing, tempDir);
        assertEquals(2, exitCode, "missing registry must be a usage/config error (exit 2)");
    }

    @Test
    @DisplayName("guard report names only the hash prefix and path, never the plaintext")
    void reportNamesOnlyHashPrefixAndPath(@TempDir Path tempDir) throws Exception {
        String syntheticToken = "SyntheticBlockedToken" + System.nanoTime();
        String digest = sha256Hex(syntheticToken);

        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path leakFile = tree.resolve("leak.txt");
        Files.writeString(leakFile, "prefix " + syntheticToken + " suffix\n", StandardCharsets.UTF_8);

        Path registry = writeRegistry(tempDir, List.of(digest));

        Path script = repoRoot().resolve(GUARD_SCRIPT);
        ProcessBuilder pb = new ProcessBuilder(
                "python3",
                script.toString(),
                "--root", tree.toString(),
                "--registry", registry.toString(),
                "--json");
        pb.directory(tempDir.toFile());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "leak guard did not finish within 60s");

        assertEquals(1, process.exitValue());
        assertTrue(output.contains("hash_prefix"), "report must include a hash prefix field");
        assertTrue(output.contains(digest.substring(0, 12)), "report must include the hash prefix");
        assertFalse(output.contains(syntheticToken), "report must never contain the plaintext token");
    }
}
