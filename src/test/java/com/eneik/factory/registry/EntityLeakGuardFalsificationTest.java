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
 * Falsification tests for {@code scripts/entity_leak_guard.py}.
 *
 * <p>Each test deliberately injects a blocked token into a temporary fixture
 * tree and asserts that the guard fails (non-zero exit) and that its report
 * names only the hash prefix and file path. The plaintext token is generated
 * at test time and never committed, so no test depends on a plaintext blocked
 * name existing inside the repository.</p>
 */
class EntityLeakGuardFalsificationTest {

    private static final Path GUARD = Path.of("scripts", "entity_leak_guard.py");

    @TempDir
    Path tempDir;

    @Test
    void injectedBlockedTokenProducesNonZeroExitAndHashOnlyReport() throws Exception {
        String blockedToken = "InjectedBlockedToken" + System.nanoTime();
        String digest = sha256Hex(blockedToken);

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + digest + "\"]}",
                StandardCharsets.UTF_8);

        Path leakFile = tempDir.resolve("leaking.txt");
        Files.writeString(
                leakFile,
                "harmless line\nthis line contains " + blockedToken + " inside\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, registry);

        assertNotEquals(0, result.exitCode, "guard must fail on an injected blocked token");
        assertTrue(result.stdout.contains("LEAK"), "report must flag a leak");
        assertTrue(
                result.stdout.contains(digest.substring(0, 12)),
                "report must name the hash prefix");
        assertTrue(
                result.stdout.contains(leakFile.toString()),
                "report must name the leaking file path");
        assertFalse(
                result.stdout.contains(blockedToken),
                "report must never print the plaintext blocked token");
    }

    @Test
    void cleanTreePassesWithZeroExit() throws Exception {
        String digest = sha256Hex("SomeTokenThatIsNotPresent" + System.nanoTime());
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + digest + "\"]}",
                StandardCharsets.UTF_8);

        Path cleanFile = tempDir.resolve("clean.txt");
        Files.writeString(cleanFile, "nothing to see here\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, registry);

        assertEquals(0, result.exitCode, "clean tree must pass");
        assertTrue(result.stdout.contains("CLEAN"), "report must state CLEAN");
    }

    @Test
    void registryContainingPlaintextIsRejected() throws Exception {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"not-a-sha256-digest\"]}",
                StandardCharsets.UTF_8);

        Path cleanFile = tempDir.resolve("clean.txt");
        Files.writeString(cleanFile, "nothing\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, registry);

        assertEquals(2, result.exitCode, "malformed registry must be a config error");
    }

    @Test
    void missingRegistryIsAConfigError() throws Exception {
        Path missing = tempDir.resolve("does-not-exist.json");
        Path cleanFile = tempDir.resolve("clean.txt");
        Files.writeString(cleanFile, "nothing\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, missing);

        assertEquals(2, result.exitCode, "missing registry must be a config error");
    }

    private GuardResult runGuard(Path root, Path registry) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                GUARD.toString(),
                "--root", root.toString(),
                "--registry", registry.toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("guard process did not finish in time");
        }
        return new GuardResult(process.exitValue(), output);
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

    private static final class GuardResult {
        final int exitCode;
        final String stdout;

        GuardResult(int exitCode, String stdout) {
            this.exitCode = exitCode;
            this.stdout = stdout;
        }
    }
}
