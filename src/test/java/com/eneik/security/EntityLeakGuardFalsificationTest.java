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
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the blind entity leak guard.
 *
 * <p>These tests deliberately inject a blocked hash token into a fixture tree and
 * assert that the guard reports a non-zero result. They never rely on a plaintext
 * blocked name existing inside the repository: the blocked token is synthesized
 * in-test from a fixed seed string and only its SHA-256 hash is written to the
 * blocked-hash fixture.</p>
 */
class EntityLeakGuardFalsificationTest {

    private static final String SYNTHETIC_BLOCKED_NAME = "synthetic-blocked-entity-fixture";

    @TempDir
    Path tempDir;

    @Test
    void guardReturnsNonZeroWhenBlockedTokenIsInjected() throws Exception {
        String blockedHash = sha256Hex(SYNTHETIC_BLOCKED_NAME);
        Path blockedHashes = writeBlockedHashes(blockedHash);
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("leaking.txt"), "prefix " + SYNTHETIC_BLOCKED_NAME + " suffix\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, blockedHashes);

        assertNotEquals(0, result.exitCode(), "guard must fail when a blocked token is present");
        assertTrue(result.stdout().contains(blockedHash), "report must name the offending hash");
        assertTrue(result.stdout().contains("leaking.txt"), "report must name the offending file path");
        assertFalse(result.stdout().contains(SYNTHETIC_BLOCKED_NAME),
                "report must never echo the plaintext blocked name");
    }

    @Test
    void guardReturnsZeroOnCleanTree() throws Exception {
        String blockedHash = sha256Hex(SYNTHETIC_BLOCKED_NAME);
        Path blockedHashes = writeBlockedHashes(blockedHash);
        Path tree = Files.createDirectories(tempDir.resolve("clean"));
        Files.writeString(tree.resolve("clean.txt"), "nothing sensitive here\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, blockedHashes);

        assertEquals(0, result.exitCode(), "guard must pass on a clean tree");
    }

    @Test
    void guardReportNamesOnlyHashAndPath() throws Exception {
        String blockedHash = sha256Hex(SYNTHETIC_BLOCKED_NAME);
        Path blockedHashes = writeBlockedHashes(blockedHash);
        Path tree = Files.createDirectories(tempDir.resolve("report"));
        Files.writeString(tree.resolve("nested.txt"), SYNTHETIC_BLOCKED_NAME + "\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, blockedHashes);

        List<String> lines = result.stdout().lines().filter(l -> l.contains(blockedHash)).toList();
        assertFalse(lines.isEmpty(), "at least one report line must reference the hash");
        for (String line : lines) {
            assertFalse(line.contains(SYNTHETIC_BLOCKED_NAME),
                    "report line must not leak the plaintext token: " + line);
        }
    }

    private Path writeBlockedHashes(String hash) throws IOException {
        Path file = tempDir.resolve("blocked_hashes.json");
        Files.writeString(file, "{\"blocked\":[\"" + hash + "\"]}\n", StandardCharsets.UTF_8);
        return file;
    }

    private GuardResult runGuard(Path tree, Path blockedHashes) throws IOException, InterruptedException {
        Path script = Path.of("scripts", "entity_leak_guard.py");
        assertTrue(Files.exists(script), "entity_leak_guard.py must exist at scripts/entity_leak_guard.py");
        ProcessBuilder builder = new ProcessBuilder(
                "python3", script.toString(),
                "--root", tree.toString(),
                "--blocked-hashes", blockedHashes.toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.waitFor();
        return new GuardResult(exit, output);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private record GuardResult(int exitCode, String stdout) {
    }
}
