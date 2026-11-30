package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
 * Falsification tests for {@code scripts/entity_leak_guard.py}.
 *
 * <p>The guard is only trustworthy if it is proven to fail when it must. Each
 * test seeds a temporary tree with a synthetic token, hashes that token into a
 * temporary registry, and asserts the guard's exit code and report. The
 * synthetic token is generated at runtime and never committed, so no plaintext
 * blocked name exists anywhere in the repository.</p>
 */
class EntityLeakGuardContractTest {

    private static final String SYNTHETIC_TOKEN = "zzq-synthetic-leak-token-91fbd29e";

    @Test
    void injectedBlockedTokenProducesNonZeroExitAndHashOnlyReport(@TempDir Path tempDir)
            throws Exception {
        Path root = Files.createDirectories(tempDir.resolve("tree"));
        Path leaking = root.resolve("Leaking.java");
        Files.write(
                leaking,
                ("class Leaking { String s = \"" + SYNTHETIC_TOKEN + "\"; }\n")
                        .getBytes(StandardCharsets.UTF_8));

        Path registry = writeRegistry(tempDir, List.of(sha256Hex(SYNTHETIC_TOKEN)));

        GuardResult result = runGuard(root, registry);

        assertEquals(1, result.exitCode, "guard must fail on an injected blocked token");
        assertTrue(result.stdout.contains("LEAK"), "report must name the leak");
        assertTrue(
                result.stdout.contains(leaking.toString()),
                "report must name the leaking file path");
        assertTrue(
                result.stdout.contains(sha256Hex(SYNTHETIC_TOKEN).substring(0, 12)),
                "report must name the hash prefix");
        assertFalse(
                result.stdout.contains(SYNTHETIC_TOKEN),
                "report must never print the plaintext blocked name");
    }

    @Test
    void cleanTreeProducesZeroExit(@TempDir Path tempDir) throws Exception {
        Path root = Files.createDirectories(tempDir.resolve("tree"));
        Files.write(
                root.resolve("Clean.java"),
                "class Clean { int x = 1; }\n".getBytes(StandardCharsets.UTF_8));

        Path registry = writeRegistry(tempDir, List.of(sha256Hex(SYNTHETIC_TOKEN)));

        GuardResult result = runGuard(root, registry);

        assertEquals(0, result.exitCode, "clean tree must pass the gate");
        assertTrue(result.stdout.contains("CLEAN"), "report must state CLEAN");
    }

    @Test
    void registryContainingPlaintextIsRejectedWithConfigError(@TempDir Path tempDir)
            throws Exception {
        Path root = Files.createDirectories(tempDir.resolve("tree"));
        Files.write(
                root.resolve("Clean.java"),
                "class Clean {}\n".getBytes(StandardCharsets.UTF_8));

        Path registry = writeRegistry(tempDir, List.of(SYNTHETIC_TOKEN));

        GuardResult result = runGuard(root, registry);

        assertEquals(2, result.exitCode, "plaintext registry entry must be a config error");
        assertTrue(
                result.stderr.contains("SHA-256"),
                "error must explain that only digests are accepted");
    }

    @Test
    void missingRegistryProducesConfigError(@TempDir Path tempDir) throws Exception {
        Path root = Files.createDirectories(tempDir.resolve("tree"));
        Files.write(
                root.resolve("Clean.java"),
                "class Clean {}\n".getBytes(StandardCharsets.UTF_8));

        GuardResult result = runGuard(root, tempDir.resolve("absent.json"));

        assertEquals(2, result.exitCode, "missing registry must be a config error");
    }

    private static Path writeRegistry(Path dir, List<String> entries) throws IOException {
        StringBuilder json = new StringBuilder("{\"blocked_hashes\": [");
        for (int i = 0; i < entries.size(); i++) {
            if (i > 0) {
                json.append(", ");
            }
            json.append('"').append(entries.get(i)).append('"');
        }
        json.append("]}");
        Path registry = dir.resolve("blocked_hashes.json");
        Files.write(registry, json.toString().getBytes(StandardCharsets.UTF_8));
        return registry;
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
        Path script = Path.of("scripts", "entity_leak_guard.py").toAbsolutePath();
        assertTrue(Files.isRegularFile(script), "guard script must exist at " + script);

        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                script.toString(),
                "--root",
                root.toString(),
                "--registry",
                registry.toString());
        builder.redirectErrorStream(false);
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "guard must terminate");
        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    private static final class GuardResult {
        private final int exitCode;
        private final String stdout;
        private final String stderr;

        private GuardResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }
}
