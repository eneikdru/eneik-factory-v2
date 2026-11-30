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
 * Falsification tests for the blind SHA-256 leak guard.
 *
 * <p>Popper (BARCAN-TAG-06): a gate is only proven when it is shown to fail on
 * a deliberately injected defect. Each test therefore injects a leak into a
 * temporary tree and asserts the guard refuses it. The blocked token is
 * generated at runtime and only its SHA-256 digest is written to the registry,
 * so no plaintext blocked name ever exists inside the repository.</p>
 */
class EntityLeakGuardFalsificationTest {

    /** Fixed, deterministic token used as the injected blocked name. */
    private static final String INJECTED_TOKEN = "Zq7InjectedBlockedToken9f3a";

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @Test
    void injectedBlockedTokenIsDetectedAndExitCodeIsNonZero(@TempDir Path tempDir) throws Exception {
        Path registry = writeRegistry(tempDir, INJECTED_TOKEN);
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path leakingFile = tree.resolve("Leaking.java");
        Files.writeString(
                leakingFile,
                "class Leaking {\n    String name = \"" + INJECTED_TOKEN + "\";\n}\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertNotEquals(0, result.exitCode, "guard must refuse a leaking tree");
        assertEquals(1, result.exitCode, "leak exit code is 1");
        assertTrue(result.stdout.contains("LEAK DETECTED"), result.stdout);
        assertTrue(result.stdout.contains("Leaking.java"), result.stdout);
        assertFalse(
                result.stdout.contains(INJECTED_TOKEN),
                "report must never print the plaintext blocked name");
    }

    @Test
    void reportNamesOnlyHashPrefixAndPath(@TempDir Path tempDir) throws Exception {
        Path registry = writeRegistry(tempDir, INJECTED_TOKEN);
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(
                tree.resolve("notes.md"),
                "context bundle mentions " + INJECTED_TOKEN + " here\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(1, result.exitCode, result.stdout);
        String expectedPrefix = sha256Hex(INJECTED_TOKEN).substring(0, 12);
        assertTrue(
                result.stdout.contains("hash_prefix=" + expectedPrefix),
                "report must carry the hash prefix: " + result.stdout);
        assertTrue(result.stdout.contains("notes.md"), result.stdout);
        assertFalse(result.stdout.contains(INJECTED_TOKEN), result.stdout);
    }

    @Test
    void cleanTreePassesWithZeroExitCode(@TempDir Path tempDir) throws Exception {
        Path registry = writeRegistry(tempDir, INJECTED_TOKEN);
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(
                tree.resolve("Clean.java"),
                "class Clean {\n    int value = 42;\n}\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(0, result.exitCode, result.stdout);
        assertTrue(result.stdout.contains("result: CLEAN"), result.stdout);
    }

    @Test
    void registryContainingPlaintextIsRejected(@TempDir Path tempDir) throws Exception {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + INJECTED_TOKEN + "\"]}",
                StandardCharsets.UTF_8);
        Path tree = Files.createDirectories(tempDir.resolve("tree"));

        GuardResult result = runGuard(tree, registry);

        assertEquals(2, result.exitCode, "malformed registry is a config error");
        assertFalse(result.stdout.contains(INJECTED_TOKEN), result.stdout);
    }

    @Test
    void missingRegistryIsAConfigError(@TempDir Path tempDir) throws Exception {
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path missing = tempDir.resolve("does-not-exist.json");

        GuardResult result = runGuard(tree, missing);

        assertEquals(2, result.exitCode, result.stdout);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static Path writeRegistry(Path tempDir, String blockedName) throws IOException {
        Path registry = tempDir.resolve("blocked_hashes.json");
        String payload = "{\n  \"blocked_hashes\": [\"" + sha256Hex(blockedName) + "\"]\n}\n";
        Files.writeString(registry, payload, StandardCharsets.UTF_8);
        return registry;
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

    private static GuardResult runGuard(Path root, Path registry) throws Exception {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD_SCRIPT);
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

    private static final class GuardResult {
        private final int exitCode;
        private final String stdout;

        private GuardResult(int exitCode, String stdout) {
            this.exitCode = exitCode;
            this.stdout = stdout;
        }
    }
}
