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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the blind leak guard gate (BARCAN-TAG-06, Popper D008).
 *
 * <p>These tests deliberately inject a blocked token into a seeded tree and
 * assert that the guard refuses the run with a non-zero exit code. The blocked
 * name is generated at runtime and never committed as a plaintext fixture.
 */
class EntityLeakGuardGateTest {

    private static final String BLOCKED_NAME = "Zq7SyntheticBlockedToken";

    @Test
    void injectedBlockedTokenMakesGuardExitNonZero(@TempDir Path tempDir) throws Exception {
        Path registry = writeRegistry(tempDir, sha256Hex(BLOCKED_NAME));
        Path seeded = tempDir.resolve("src/leak.py");
        Files.createDirectories(seeded.getParent());
        Files.writeString(seeded, "value = '" + BLOCKED_NAME + "'\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, registry);

        assertEquals(1, result.exitCode, "guard must fail on an injected blocked token");
        assertTrue(result.stdout.contains("LEAK"), result.stdout);
        assertTrue(result.stdout.contains(seeded.toString()), result.stdout);
        assertFalse(result.stdout.contains(BLOCKED_NAME), "report must not leak plaintext");
    }

    @Test
    void cleanTreePassesWithZeroExit(@TempDir Path tempDir) throws Exception {
        Path registry = writeRegistry(tempDir, sha256Hex(BLOCKED_NAME));
        Path clean = tempDir.resolve("src/clean.py");
        Files.createDirectories(clean.getParent());
        Files.writeString(clean, "value = 'nothing-to-see'\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, registry);

        assertEquals(0, result.exitCode, result.stdout + result.stderr);
        assertTrue(result.stdout.contains("CLEAN"), result.stdout);
    }

    @Test
    void plaintextRegistryEntryIsRejected(@TempDir Path tempDir) throws Exception {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + BLOCKED_NAME + "\"]}",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, registry);

        assertEquals(2, result.exitCode, "plaintext registry must be a usage error");
        assertNotEquals(0, result.exitCode);
    }

    private static Path writeRegistry(Path dir, String digest) throws IOException {
        Path registry = dir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + digest + "\"]}",
                StandardCharsets.UTF_8);
        return registry;
    }

    private static GuardResult runGuard(Path root, Path registry) throws Exception {
        String script = locateGuardScript();
        ProcessBuilder builder = new ProcessBuilder(
                "python3", script, "--root", root.toString(), "--registry", registry.toString());
        builder.redirectErrorStream(false);
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "guard timed out");
        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    private static String locateGuardScript() {
        Path direct = Path.of("scripts", "entity_leak_guard.py").toAbsolutePath();
        if (Files.isRegularFile(direct)) {
            return direct.toString();
        }
        Path parent = Path.of("..", "scripts", "entity_leak_guard.py").toAbsolutePath();
        if (Files.isRegularFile(parent)) {
            return parent.toString();
        }
        throw new IllegalStateException("scripts/entity_leak_guard.py not found");
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            builder.append(String.format("%02x", b));
        }
        return builder.toString();
    }

    private record GuardResult(int exitCode, String stdout, String stderr) {}
}
