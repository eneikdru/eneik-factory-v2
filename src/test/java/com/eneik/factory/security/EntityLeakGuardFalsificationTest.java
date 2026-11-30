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
 * Falsification tests for the blind SHA-256 leak guard.
 *
 * <p>Popper D008: a gate that only passes when nothing is wrong is not a gate.
 * These tests deliberately inject a blocked token into a temporary tree and
 * assert that the guard fails (non-zero exit) and that its report names only
 * the hash prefix and file path, never the plaintext token.
 *
 * <p>The blocked token is generated at runtime and never committed, so the
 * repository itself contains no plaintext blocked name.
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    @Test
    void injectedBlockedTokenCausesNonZeroExitAndHashOnlyReport() throws Exception {
        String blockedToken = "injected-blocked-token-" + System.nanoTime();
        String digest = sha256Hex(blockedToken);

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + digest + "\"]}",
                StandardCharsets.UTF_8);

        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path leakingFile = tree.resolve("leaking.java");
        Files.writeString(
                leakingFile,
                "class Leaking { String s = \"" + blockedToken + "\"; }\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tree, registry);

        assertEquals(1, result.exitCode, "guard must exit non-zero on a leak");
        assertTrue(
                result.stdout.contains("LEAK"),
                "report must flag a leak; stdout was: " + result.stdout);
        assertTrue(
                result.stdout.contains(digest.substring(0, 12)),
                "report must name the hash prefix; stdout was: " + result.stdout);
        assertTrue(
                result.stdout.contains(leakingFile.toString()),
                "report must name the leaking file path; stdout was: " + result.stdout);
        assertFalse(
                result.stdout.contains(blockedToken),
                "report must never print the plaintext blocked token");
        assertFalse(
                result.stderr.contains(blockedToken),
                "stderr must never print the plaintext blocked token");
    }

    @Test
    void cleanTreePassesWithZeroExit() throws Exception {
        String blockedToken = "never-present-token-" + System.nanoTime();
        String digest = sha256Hex(blockedToken);

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + digest + "\"]}",
                StandardCharsets.UTF_8);

        Path tree = Files.createDirectories(tempDir.resolve("clean"));
        Files.writeString(
                tree.resolve("clean.java"),
                "class Clean { int x = 1; }\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tree, registry);

        assertEquals(0, result.exitCode, "clean tree must exit zero");
        assertTrue(
                result.stdout.contains("CLEAN"),
                "report must state CLEAN; stdout was: " + result.stdout);
    }

    @Test
    void registryRejectsPlaintextEntry() throws Exception {
        Path registry = tempDir.resolve("bad_registry.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"not-a-hash\"]}",
                StandardCharsets.UTF_8);

        Path tree = Files.createDirectories(tempDir.resolve("any"));
        Files.writeString(tree.resolve("a.java"), "class A {}\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tree, registry);

        assertEquals(2, result.exitCode, "malformed registry must exit 2");
        assertNotEquals(0, result.exitCode);
    }

    @Test
    void committedRegistryContainsOnlyHexDigests() throws Exception {
        Path registry = Path.of("docs", "factory-2.0", "blocked_hashes.json");
        assertTrue(Files.isRegularFile(registry), "committed registry must exist");
        String content = Files.readString(registry, StandardCharsets.UTF_8);
        // The registry must never contain a plaintext blocked name; every
        // entry in blocked_hashes must be a 64-char lowercase hex digest.
        int idx = content.indexOf("\"blocked_hashes\"");
        assertTrue(idx >= 0, "registry must declare blocked_hashes");
        int open = content.indexOf('[', idx);
        int close = content.indexOf(']', open);
        assertTrue(open >= 0 && close > open, "blocked_hashes must be a JSON array");
        String arrayBody = content.substring(open + 1, close).trim();
        if (arrayBody.isEmpty()) {
            return;
        }
        for (String raw : arrayBody.split(",")) {
            String entry = raw.trim().replace("\"", "");
            assertEquals(64, entry.length(), "registry entry must be a SHA-256 digest");
            assertTrue(
                    entry.matches("[0-9a-f]{64}"),
                    "registry entry must be lowercase hex: " + entry);
        }
    }

    private ProcessResult runGuard(Path root, Path registry) throws IOException, InterruptedException {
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
        assertTrue(finished, "guard process must finish within 60s");
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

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

    private record ProcessResult(int exitCode, String stdout, String stderr) {}
}
