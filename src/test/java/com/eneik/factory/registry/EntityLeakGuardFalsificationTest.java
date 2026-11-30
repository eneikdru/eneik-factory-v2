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
 * <p>The guard is proven to fail when it must: a blocked hash injected into a
 * fixture must produce a non-zero exit code and a report naming only the hash
 * prefix and file path. No plaintext blocked name is ever written into the
 * repository: the fixture is generated in a temporary directory at test time
 * and the blocked hash is computed from a synthetic token.</p>
 */
class EntityLeakGuardFalsificationTest {

    private static final String SYNTHETIC_BLOCKED_TOKEN = "zzq-synthetic-blocked-token-91fbd29e";

    @TempDir
    Path tempDir;

    @Test
    void injectedBlockedHashProducesNonZeroExitAndHashOnlyReport() throws Exception {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + sha256Hex(SYNTHETIC_BLOCKED_TOKEN) + "\"]}",
                StandardCharsets.UTF_8);

        Path leakingFile = tempDir.resolve("leaking.txt");
        Files.writeString(
                leakingFile,
                "harmless line\nthis line contains " + SYNTHETIC_BLOCKED_TOKEN + " inside it\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tempDir, registry);

        assertNotEquals(0, result.exitCode, "guard must fail when a blocked hash is present");
        assertTrue(result.stdout.contains("LEAK"), "report must flag a leak");
        assertTrue(result.stdout.contains("hash_prefix="), "report must name the hash prefix");
        assertTrue(result.stdout.contains("leaking.txt"), "report must name the file path");
        assertFalse(
                result.stdout.contains(SYNTHETIC_BLOCKED_TOKEN),
                "report must never echo the plaintext blocked token");
    }

    @Test
    void cleanTreeProducesZeroExit() throws Exception {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + sha256Hex(SYNTHETIC_BLOCKED_TOKEN) + "\"]}",
                StandardCharsets.UTF_8);

        Path cleanFile = tempDir.resolve("clean.txt");
        Files.writeString(cleanFile, "nothing to see here\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tempDir, registry);

        assertEquals(0, result.exitCode, "guard must pass on a clean tree");
        assertTrue(result.stdout.contains("CLEAN"), "report must state CLEAN");
    }

    @Test
    void registryRejectsPlaintextEntries() throws Exception {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + SYNTHETIC_BLOCKED_TOKEN + "\"]}",
                StandardCharsets.UTF_8);

        Path cleanFile = tempDir.resolve("clean.txt");
        Files.writeString(cleanFile, "nothing to see here\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tempDir, registry);

        assertEquals(2, result.exitCode, "a registry holding plaintext must be a config error");
    }

    private ProcessResult runGuard(Path root, Path registry) throws IOException, InterruptedException {
        Path script = locateGuardScript();
        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                script.toString(),
                "--root", root.toString(),
                "--registry", registry.toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "guard process must terminate");
        return new ProcessResult(process.exitValue(), output);
    }

    private static Path locateGuardScript() {
        Path direct = Path.of("scripts", "entity_leak_guard.py");
        if (Files.isRegularFile(direct)) {
            return direct;
        }
        Path parent = Path.of("..", "scripts", "entity_leak_guard.py");
        if (Files.isRegularFile(parent)) {
            return parent;
        }
        throw new IllegalStateException("scripts/entity_leak_guard.py not found from working directory");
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

    private static final class ProcessResult {
        final int exitCode;
        final String stdout;

        ProcessResult(int exitCode, String stdout) {
            this.exitCode = exitCode;
            this.stdout = stdout;
        }
    }
}
