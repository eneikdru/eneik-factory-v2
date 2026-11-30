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
 * <p>The guard is only useful if it fails when it must. These tests inject a
 * blocked token into a seeded tree and assert that the guard exits non-zero and
 * that its report names only the hash prefix and the file path. The blocked
 * token is generated inside the test and hashed at runtime, so no plaintext
 * blocked name is ever committed to the repository.</p>
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @Test
    void cleanTreeExitsZero(@TempDir Path tempDir) throws Exception {
        Path root = tempDir.resolve("clean");
        Files.createDirectories(root);
        Files.writeString(root.resolve("notes.md"), "nothing to see here\n", StandardCharsets.UTF_8);

        Path registry = writeRegistry(tempDir, List.of());
        GuardResult result = runGuard(root, registry);

        assertEquals(0, result.exitCode, "clean tree must exit 0; stderr=" + result.stderr);
        assertTrue(result.stdout.contains("result: CLEAN"), "report must state CLEAN");
    }

    @Test
    void injectedBlockedTokenExitsNonZeroAndNamesOnlyHashAndPath(@TempDir Path tempDir) throws Exception {
        String blockedToken = "InjectedBlockedToken" + System.nanoTime();
        String digest = sha256Hex(blockedToken);

        Path root = tempDir.resolve("leaking");
        Files.createDirectories(root);
        Path leakingFile = root.resolve("leak.md");
        Files.writeString(leakingFile, "prefix " + blockedToken + " suffix\n", StandardCharsets.UTF_8);

        Path registry = writeRegistry(tempDir, List.of(digest));
        GuardResult result = runGuard(root, registry);

        assertNotEquals(0, result.exitCode, "injected leak must exit non-zero");
        assertEquals(1, result.exitCode, "leak must use exit code 1; stderr=" + result.stderr);
        assertTrue(result.stdout.contains("LEAK"), "report must flag a leak");
        assertTrue(result.stdout.contains(leakingFile.toString()), "report must name the file path");
        assertTrue(result.stdout.contains(digest.substring(0, 12)), "report must name the hash prefix");
        assertFalse(result.stdout.contains(blockedToken), "report must never print the plaintext token");
        assertFalse(result.stderr.contains(blockedToken), "stderr must never print the plaintext token");
    }

    @Test
    void registryContainingPlaintextIsRejected(@TempDir Path tempDir) throws Exception {
        Path root = tempDir.resolve("any");
        Files.createDirectories(root);
        Files.writeString(root.resolve("a.md"), "text\n", StandardCharsets.UTF_8);

        Path registry = tempDir.resolve("bad_registry.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"not-a-digest\"]}",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(root, registry);

        assertEquals(2, result.exitCode, "a registry with a non-digest entry must exit 2");
    }

    @Test
    void missingRegistryExitsTwo(@TempDir Path tempDir) throws Exception {
        Path root = tempDir.resolve("any");
        Files.createDirectories(root);
        Files.writeString(root.resolve("a.md"), "text\n", StandardCharsets.UTF_8);

        Path missing = tempDir.resolve("does-not-exist.json");
        GuardResult result = runGuard(root, missing);

        assertEquals(2, result.exitCode, "a missing registry must exit 2");
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static Path writeRegistry(Path tempDir, List<String> digests) throws IOException {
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
        builder.directory(Path.of("").toAbsolutePath().toFile());
        builder.redirectErrorStream(false);
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new GuardResult(process.exitValue(), stdout, stderr);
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
}
