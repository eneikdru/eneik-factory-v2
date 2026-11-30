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
import java.util.Locale;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the blind entity leak guard.
 *
 * <p>These tests do not try to prove that the guard passes on a clean tree. They try to
 * prove that it fails when it must: a blocked token is injected into a fixture and the
 * guard is required to return a non-zero result and to name only the hash and the file
 * path in its report.
 *
 * <p>Determinism: the fixture token is a fixed literal, the hash algorithm is fixed, and
 * no randomness or wall-clock value feeds any assertion.
 */
class EntityLeakGuardFalsificationTest {

    private static final String FIXTURE_TOKEN = "fixture-blocked-token-7f3a9c";

    @Test
    void injectedBlockedTokenProducesNonZeroResult(@TempDir Path tempDir) throws IOException {
        Path tree = tempDir.resolve("tree");
        Files.createDirectories(tree.resolve("src"));
        Files.writeString(
                tree.resolve("src/leaking.txt"),
                "harmless preamble\n" + FIXTURE_TOKEN + "\nharmless epilogue\n",
                StandardCharsets.UTF_8);

        String hash = sha256Hex(FIXTURE_TOKEN);
        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "{\"hashes\":[\"" + hash + "\"]}", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, blockedHashes);

        assertNotEquals(0, result.exitCode, "guard must refuse a tree containing a blocked token");
        assertTrue(
                result.report.contains(hash),
                "report must name the offending hash, was: " + result.report);
        assertTrue(
                result.report.contains("src/leaking.txt") || result.report.contains("leaking.txt"),
                "report must name the offending file path, was: " + result.report);
    }

    @Test
    void reportNeverEchoesThePlaintextToken(@TempDir Path tempDir) throws IOException {
        Path tree = tempDir.resolve("tree");
        Files.createDirectories(tree);
        Files.writeString(tree.resolve("leak.md"), FIXTURE_TOKEN, StandardCharsets.UTF_8);

        String hash = sha256Hex(FIXTURE_TOKEN);
        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "{\"hashes\":[\"" + hash + "\"]}", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, blockedHashes);

        assertNotEquals(0, result.exitCode, "guard must refuse a tree containing a blocked token");
        assertFalse(
                result.report.contains(FIXTURE_TOKEN),
                "report must not echo the plaintext blocked token, was: " + result.report);
    }

    @Test
    void cleanTreePassesSoTheGateIsNotAlwaysRed(@TempDir Path tempDir) throws IOException {
        Path tree = tempDir.resolve("tree");
        Files.createDirectories(tree);
        Files.writeString(tree.resolve("clean.txt"), "nothing to see here\n", StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"hashes\":[\"" + sha256Hex(FIXTURE_TOKEN) + "\"]}",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, blockedHashes);

        assertEquals(0, result.exitCode, "guard must pass a tree with no blocked token, report: " + result.report);
    }

    private static GuardResult runGuard(Path tree, Path blockedHashes) throws IOException {
        Path script = locateGuardScript();
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toString());
        command.add("--root");
        command.add(tree.toString());
        command.add("--blocked-hashes");
        command.add(blockedHashes.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode;
        try {
            exitCode = process.waitFor();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted while waiting for entity_leak_guard.py", interrupted);
        }
        return new GuardResult(exitCode, output);
    }

    private static Path locateGuardScript() throws IOException {
        Path direct = Path.of("scripts", "entity_leak_guard.py");
        if (Files.isRegularFile(direct)) {
            return direct;
        }
        Path parent = Path.of("..", "scripts", "entity_leak_guard.py");
        if (Files.isRegularFile(parent)) {
            return parent;
        }
        try (Stream<Path> walk = Files.walk(Path.of("."), 4)) {
            return walk.filter(path -> path.getFileName().toString().equals("entity_leak_guard.py"))
                    .findFirst()
                    .orElseThrow(() -> new IOException("scripts/entity_leak_guard.py not found from working directory"));
        }
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(String.format(Locale.ROOT, "%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the JVM specification", impossible);
        }
    }

    private record GuardResult(int exitCode, String report) {}
}
