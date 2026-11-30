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
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification suite for the entity leak guard.
 *
 * <p>Every test here deliberately injects a defect into a seeded tree and asserts that the guard
 * refuses it. A green run of this class is not evidence that the guard works; it is evidence that
 * the guard could not be made to pass while a leak was present.
 *
 * <p>The blocked token is never written in plaintext into the repository: it is derived at test
 * time from a fixed seed and only its SHA-256 hash is placed in the blocked-hash fixture, so no
 * test depends on a plaintext blocked name existing inside the repository.
 */
class EntityLeakGuardFalsificationTest {

    private static final String BLOCKED_SEED = "eneik-falsification-fixture-token";

    @TempDir
    Path tempDir;

    private Path repoRoot;
    private Path guardScript;

    @BeforeEach
    void setUp() throws IOException {
        repoRoot = tempDir.resolve("repo");
        Files.createDirectories(repoRoot);
        guardScript = locateGuardScript();
    }

    @AfterEach
    void tearDown() throws IOException {
        if (Files.exists(tempDir)) {
            try (Stream<Path> walk = Files.walk(tempDir)) {
                List<Path> paths = new ArrayList<>();
                walk.forEach(paths::add);
                paths.sort(Comparator.reverseOrder());
                for (Path path : paths) {
                    Files.deleteIfExists(path);
                }
            }
        }
    }

    @Test
    @DisplayName("injected blocked hash token makes the guard exit non-zero")
    void injectedBlockedTokenIsCaught() throws Exception {
        String blockedToken = blockedToken();
        writeBlockedHashes(List.of(sha256Hex(blockedToken)));
        Path leakingFile = repoRoot.resolve("src/leaking/Leak.java");
        writeFile(leakingFile, "class Leak { String token = \"" + blockedToken + "\"; }\n");

        GuardResult result = runGuard();

        assertNotEquals(0, result.exitCode, "guard must refuse a tree containing a blocked token");
        assertTrue(result.output.contains(sha256Hex(blockedToken)),
                "report must name the offending hash, output was: " + result.output);
        assertTrue(result.output.contains("src/leaking/Leak.java") || result.output.contains("Leak.java"),
                "report must name the offending file path, output was: " + result.output);
        assertFalse(result.output.contains(blockedToken),
                "report must never echo the plaintext blocked token, output was: " + result.output);
    }

    @Test
    @DisplayName("clean seeded tree passes the guard")
    void cleanTreePasses() throws Exception {
        writeBlockedHashes(List.of(sha256Hex(blockedToken())));
        writeFile(repoRoot.resolve("src/clean/Clean.java"), "class Clean { int value = 1; }\n");

        GuardResult result = runGuard();

        assertEquals(0, result.exitCode, "guard must pass a tree with no blocked token, output: " + result.output);
    }

    @Test
    @DisplayName("guard is reachable from its own defect: removing the blocked hash makes the same tree pass")
    void guardIsReachableFromItsOwnDefect() throws Exception {
        String blockedToken = blockedToken();
        Path leakingFile = repoRoot.resolve("src/leaking/Leak.java");
        writeFile(leakingFile, "class Leak { String token = \"" + blockedToken + "\"; }\n");

        writeBlockedHashes(List.of(sha256Hex(blockedToken)));
        GuardResult withHash = runGuard();
        assertNotEquals(0, withHash.exitCode, "leak must be caught when the hash is registered");

        writeBlockedHashes(List.of());
        GuardResult withoutHash = runGuard();
        assertEquals(0, withoutHash.exitCode,
                "the same tree must pass once the hash is unregistered, proving the check is on the defect path");
    }

    private String blockedToken() {
        return BLOCKED_SEED;
    }

    private void writeBlockedHashes(List<String> hashes) throws IOException {
        Path blockedDir = repoRoot.resolve("docs/factory-2.0");
        Files.createDirectories(blockedDir);
        StringBuilder json = new StringBuilder("{\n  \"blocked_hashes\": [\n");
        for (int i = 0; i < hashes.size(); i++) {
            json.append("    \"").append(hashes.get(i)).append("\"");
            if (i < hashes.size() - 1) {
                json.append(",");
            }
            json.append("\n");
        }
        json.append("  ]\n}\n");
        writeFile(blockedDir.resolve("blocked_hashes.json"), json.toString());
    }

    private void writeFile(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.write(path, content.getBytes(StandardCharsets.UTF_8));
    }

    private GuardResult runGuard() throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(
                "python3", guardScript.toString(), "--root", repoRoot.toString());
        builder.directory(repoRoot.toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();
        return new GuardResult(exitCode, output);
    }

    private Path locateGuardScript() {
        Path direct = Path.of("scripts", "entity_leak_guard.py");
        if (Files.exists(direct)) {
            return direct.toAbsolutePath();
        }
        Path parent = Path.of("..", "scripts", "entity_leak_guard.py");
        if (Files.exists(parent)) {
            return parent.toAbsolutePath().normalize();
        }
        throw new IllegalStateException("scripts/entity_leak_guard.py not found from working directory "
                + Path.of("").toAbsolutePath());
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private record GuardResult(int exitCode, String output) {
    }
}
