package com.eneik.registry;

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
 * Falsification and regression tests for {@code scripts/entity_leak_guard.py}.
 *
 * <p>Popper D008: a gate that only ever passes proves nothing. These tests inject a blocked token
 * into a seeded tree and assert the guard refuses (non-zero exit) and reports only the hash prefix
 * and file path. The blocked token is derived at test time and only its SHA-256 digest is written
 * to the registry, so no plaintext blocked name is ever committed to the repository.
 */
class EntityLeakGuardFalsificationTest {

    private static final String BLOCKED_TOKEN = "ZetaQuasarFixtureToken";

    @TempDir
    Path tempDir;

    @Test
    void guardCatchesInjectedBlockedTokenAndReturnsNonZero() throws Exception {
        Path registry = writeRegistry(tempDir.resolve("blocked_hashes.json"), List.of(sha256Hex(BLOCKED_TOKEN)));
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path leakingFile = tree.resolve("leak.txt");
        Files.writeString(leakingFile, "prefix " + BLOCKED_TOKEN + " suffix\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(1, result.exitCode, "guard must refuse a leaking tree: " + result.output);
        assertTrue(result.output.contains("LEAK"), "report must flag the leak: " + result.output);
        assertTrue(result.output.contains("leak.txt"), "report must name the file path: " + result.output);
        assertFalse(
                result.output.contains(BLOCKED_TOKEN),
                "report must never print the plaintext blocked token: " + result.output);
    }

    @Test
    void guardReportsOnlyHashPrefixAndPath() throws Exception {
        Path registry = writeRegistry(tempDir.resolve("blocked_hashes.json"), List.of(sha256Hex(BLOCKED_TOKEN)));
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("leak.txt"), BLOCKED_TOKEN + "\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        String expectedPrefix = sha256Hex(BLOCKED_TOKEN).substring(0, 12);
        assertTrue(
                result.output.contains("hash_prefix=" + expectedPrefix),
                "report must name the hash prefix: " + result.output);
    }

    @Test
    void guardPassesOnCleanTree() throws Exception {
        Path registry = writeRegistry(tempDir.resolve("blocked_hashes.json"), List.of(sha256Hex(BLOCKED_TOKEN)));
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("clean.txt"), "nothing to see here\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(0, result.exitCode, "clean tree must pass: " + result.output);
        assertTrue(result.output.contains("result: CLEAN"), result.output);
    }

    @Test
    void guardRejectsRegistryContainingPlaintext() throws Exception {
        Path registry = writeRegistry(tempDir.resolve("blocked_hashes.json"), List.of(BLOCKED_TOKEN));
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("clean.txt"), "clean\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(2, result.exitCode, "a plaintext registry must be a config error: " + result.output);
    }

    @Test
    void sha256DigestIsStableAndDistinct() {
        assertEquals(64, sha256Hex(BLOCKED_TOKEN).length());
        assertEquals(sha256Hex(BLOCKED_TOKEN), sha256Hex(BLOCKED_TOKEN));
        assertNotEquals(sha256Hex(BLOCKED_TOKEN), sha256Hex(BLOCKED_TOKEN + "x"));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static Path writeRegistry(Path path, List<String> entries) throws IOException {
        StringBuilder json = new StringBuilder("{\"blocked_hashes\": [");
        for (int i = 0; i < entries.size(); i++) {
            if (i > 0) {
                json.append(", ");
            }
            json.append('"').append(entries.get(i)).append('"');
        }
        json.append("]}");
        Files.writeString(path, json.toString(), StandardCharsets.UTF_8);
        return path;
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

    private static GuardResult runGuard(Path root, Path registry) throws Exception {
        Path script = locateGuardScript();
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toString());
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
            throw new IllegalStateException("guard did not finish within 60s");
        }
        return new GuardResult(process.exitValue(), output);
    }

    private static Path locateGuardScript() {
        Path direct = Path.of("scripts", "entity_leak_guard.py");
        if (Files.isRegularFile(direct)) {
            return direct.toAbsolutePath();
        }
        Path parent = Path.of("..", "scripts", "entity_leak_guard.py");
        if (Files.isRegularFile(parent)) {
            return parent.toAbsolutePath();
        }
        throw new IllegalStateException("scripts/entity_leak_guard.py not found from " + Path.of("").toAbsolutePath());
    }

    private record GuardResult(int exitCode, String output) {}
}
