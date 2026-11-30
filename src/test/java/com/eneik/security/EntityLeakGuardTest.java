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
 * Falsification tests for the blind SHA-256 entity leak guard.
 *
 * <p>The guard must catch an injected blocked token and exit non-zero while
 * reporting only the file path, line number and hash prefix. The plaintext
 * token must never appear in the guard's output.
 */
class EntityLeakGuardTest {

    private static final String SYNTHETIC_BLOCKED_TOKEN = "ZzSyntheticBlockedEntityNameQq";

    @TempDir
    Path tempDir;

    @Test
    void guardCatchesInjectedBlockedTokenAndReportsOnlyHashPrefix() throws Exception {
        Path root = tempDir.resolve("tree");
        Path surface = root.resolve("src");
        Files.createDirectories(surface);

        Path injected = surface.resolve("Injected.java");
        Files.writeString(
                injected,
                "class Injected {\n    String name = \"" + SYNTHETIC_BLOCKED_TOKEN + "\";\n}\n",
                StandardCharsets.UTF_8);

        Path registry = tempDir.resolve("blocked_hashes.json");
        String digest = sha256Hex(SYNTHETIC_BLOCKED_TOKEN);
        Files.writeString(
                registry,
                "{\"hashes\":[\"" + digest + "\"]}",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(root, registry);

        assertEquals(1, result.exitCode, "guard must exit non-zero on a blocked token");
        assertTrue(
                result.stdout.contains(digest.substring(0, 12)),
                "report must contain the hash prefix of the match");
        assertTrue(
                result.stdout.contains(injected.toString()),
                "report must contain the file path of the match");
        assertTrue(result.stdout.contains(":2:"), "report must contain the line number of the match");
        assertFalse(
                result.stdout.contains(SYNTHETIC_BLOCKED_TOKEN),
                "guard output must never contain the plaintext blocked token");
        assertFalse(
                result.stderr.contains(SYNTHETIC_BLOCKED_TOKEN),
                "guard stderr must never contain the plaintext blocked token");
    }

    @Test
    void guardExitsZeroOnCleanTreeAndReportsCounts() throws Exception {
        Path root = tempDir.resolve("clean");
        Path surface = root.resolve("src");
        Files.createDirectories(surface);
        Files.writeString(
                surface.resolve("Clean.java"),
                "class Clean {\n    int value = 42;\n}\n",
                StandardCharsets.UTF_8);

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"hashes\":[\"" + sha256Hex(SYNTHETIC_BLOCKED_TOKEN) + "\"]}",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(root, registry);

        assertEquals(0, result.exitCode, "guard must exit zero on a clean tree");
        assertTrue(
                result.stdout.contains("files_scanned=1"),
                "report must state how many files were compared");
        assertTrue(
                result.stdout.contains("hashes_compared="),
                "report must state how many hashes were compared");
        assertTrue(result.stdout.contains("matches=0"), "clean report must state zero matches");
    }

    @Test
    void guardSourceContainsNoPlaintextBlockedName() throws Exception {
        Path guardSource = Path.of("scripts", "entity_leak_guard.py");
        assertTrue(Files.exists(guardSource), "guard source must exist");
        String source = Files.readString(guardSource, StandardCharsets.UTF_8);
        assertFalse(
                source.contains(SYNTHETIC_BLOCKED_TOKEN),
                "guard source must not embed a plaintext blocked name");
        assertNotEquals(
                -1,
                source.indexOf("sha256"),
                "guard source must hash candidate tokens with SHA-256");
    }

    private ProcessResult runGuard(Path root, Path registry) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(Path.of("scripts", "entity_leak_guard.py").toString());
        command.add("--root");
        command.add(root.toString());
        command.add("--blocked-hashes");
        command.add(registry.toString());
        command.add("--surface");
        command.add("src");

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(false);
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "guard process must finish within 60 seconds");
        return new ProcessResult(process.exitValue(), stdout, stderr);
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
            throw new IllegalStateException("SHA-256 must be available", e);
        }
    }

    private record ProcessResult(int exitCode, String stdout, String stderr) {}
}
