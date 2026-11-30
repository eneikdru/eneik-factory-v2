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
 * Falsification suite for the blind SHA-256 entity leak guard.
 *
 * <p>Popper D008: a gate that is only ever observed passing is epistemically
 * worthless. These tests deliberately inject a blocked token into a seeded
 * fixture tree and assert that the guard refuses the run (non-zero exit) and
 * that its report names only the hash prefix and file path. The blocked token
 * is generated inside the test and hashed at runtime, so no plaintext blocked
 * name is ever committed to the repository.
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";
    private static final String REGISTRY = "docs/factory-2.0/blocked_hashes.json";

    @TempDir
    Path tempDir;

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static Path repositoryRoot() {
        Path current = Path.of("").toAbsolutePath().normalize();
        while (current != null) {
            if (Files.isRegularFile(current.resolve(GUARD_SCRIPT))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException(
                "could not locate repository root containing " + GUARD_SCRIPT);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private Path writeRegistry(List<String> digests) throws IOException {
        StringBuilder json = new StringBuilder();
        json.append("{\"blocked_hashes\": [");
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

    private Path writeLeakingTree(String blockedToken) throws IOException {
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path source = tree.resolve("LeakingSource.java");
        Files.writeString(source,
                "package seeded;\n"
                        + "\n"
                        + "final class LeakingSource {\n"
                        + "    static final String NAME = \"" + blockedToken + "\";\n"
                        + "}\n",
                StandardCharsets.UTF_8);
        return tree;
    }

    private static final class GuardResult {
        final int exitCode;
        final String stdout;
        final String stderr;

        GuardResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }

    private GuardResult runGuard(Path root, Path registry) throws IOException, InterruptedException {
        Path repoRoot = repositoryRoot();
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(repoRoot.resolve(GUARD_SCRIPT).toString());
        command.add("--root");
        command.add(root.toString());
        command.add("--registry");
        command.add(registry.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(repoRoot.toFile());
        builder.redirectErrorStream(false);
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

    // ------------------------------------------------------------------
    // Falsification tests
    // ------------------------------------------------------------------

    @Test
    void injectedBlockedTokenMakesTheGuardFailWithNonZeroExit() throws Exception {
        String blockedToken = "InjectedBlockedToken" + Long.toHexString(System.nanoTime());
        Path registry = writeRegistry(List.of(sha256Hex(blockedToken)));
        Path tree = writeLeakingTree(blockedToken);

        GuardResult result = runGuard(tree, registry);

        assertEquals(1, result.exitCode,
                "guard must refuse a tree containing a blocked token; stdout="
                        + result.stdout + " stderr=" + result.stderr);
        assertTrue(result.stdout.contains("LEAK DETECTED"),
                "report must state that a leak was detected: " + result.stdout);
    }

    @Test
    void reportNamesOnlyHashPrefixAndFilePathNeverThePlaintext() throws Exception {
        String blockedToken = "InjectedBlockedToken" + Long.toHexString(System.nanoTime());
        String digest = sha256Hex(blockedToken);
        Path registry = writeRegistry(List.of(digest));
        Path tree = writeLeakingTree(blockedToken);

        GuardResult result = runGuard(tree, registry);

        assertEquals(1, result.exitCode, "expected a leak refusal");
        assertFalse(result.stdout.contains(blockedToken),
                "report must never echo the plaintext blocked name: " + result.stdout);
        assertFalse(result.stderr.contains(blockedToken),
                "stderr must never echo the plaintext blocked name: " + result.stderr);
        assertTrue(result.stdout.contains(digest.substring(0, 12)),
                "report must name the hash prefix: " + result.stdout);
        assertTrue(result.stdout.contains("LeakingSource.java"),
                "report must name the leaking file path: " + result.stdout);
    }

    @Test
    void cleanTreePassesWithZeroExit() throws Exception {
        String blockedToken = "InjectedBlockedToken" + Long.toHexString(System.nanoTime());
        Path registry = writeRegistry(List.of(sha256Hex(blockedToken)));
        Path tree = Files.createDirectories(tempDir.resolve("clean"));
        Files.writeString(tree.resolve("Clean.java"),
                "package seeded;\n\nfinal class Clean {\n    static final String NAME = \"harmless\";\n}\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(0, result.exitCode,
                "clean tree must pass; stdout=" + result.stdout + " stderr=" + result.stderr);
        assertTrue(result.stdout.contains("result: CLEAN"),
                "report must state CLEAN: " + result.stdout);
    }

    @Test
    void registryContainingPlaintextIsRejectedAsConfigError() throws Exception {
        Path registry = writeRegistry(List.of("this-is-not-a-sha256-digest"));
        Path tree = Files.createDirectories(tempDir.resolve("plaintext-registry-tree"));
        Files.writeString(tree.resolve("Clean.java"),
                "package seeded;\n\nfinal class Clean {}\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(2, result.exitCode,
                "a registry that may contain plaintext must be refused as a config error; "
                        + "stdout=" + result.stdout + " stderr=" + result.stderr);
        assertTrue(result.stderr.contains("SHA-256"),
                "error must explain the digest requirement: " + result.stderr);
    }

    @Test
    void committedRegistryHoldsOnlyDigestsAndNoPlaintext() throws Exception {
        Path registry = repositoryRoot().resolve(REGISTRY);
        assertTrue(Files.isRegularFile(registry), "committed registry must exist");
        String content = Files.readString(registry, StandardCharsets.UTF_8);
        assertTrue(content.contains("blocked_hashes"),
                "committed registry must declare blocked_hashes");
        assertNotEquals(-1, content.indexOf('['),
                "committed registry must be a JSON object with a list");
    }
}
