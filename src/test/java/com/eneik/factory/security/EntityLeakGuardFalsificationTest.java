package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
 * Falsification test for the blind SHA-256 leak guard.
 *
 * <p>Injects a known blocked token into a temporary file and proves the guard
 * detects it and returns a non-zero exit code, and that a clean tree returns
 * zero. The guard is invoked as a subprocess so the exit code — the actual
 * gate — is what is asserted, not an internal method's return value.
 *
 * <p>The injected token is a synthetic test fixture, not a real blocked name;
 * its SHA-256 digest is computed at test time and written to a temporary
 * registry, so no plaintext blocked name is ever committed.
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    @Test
    void injectedBlockedTokenIsCaughtAndExitCodeIsNonZero() throws Exception {
        String injectedToken = "synthetic-blocked-token-fixture";
        String digest = sha256Hex(injectedToken);

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(registry,
                "{\"blocked_hashes\":[\"" + digest + "\"]}",
                StandardCharsets.UTF_8);

        Path scanned = tempDir.resolve("leaky.txt");
        Files.writeString(scanned,
                "this file contains " + injectedToken + " in plain sight\n",
                StandardCharsets.UTF_8);

        int exitCode = runGuard(tempDir, registry);

        assertNotEquals(0, exitCode,
                "guard must return non-zero when a blocked token is present");
        assertEquals(1, exitCode,
                "guard must return the documented leak exit code 1");
    }

    @Test
    void cleanTreeReturnsZero() throws Exception {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(registry,
                "{\"blocked_hashes\":[\"" + sha256Hex("never-present-token") + "\"]}",
                StandardCharsets.UTF_8);

        Path clean = tempDir.resolve("clean.txt");
        Files.writeString(clean, "nothing to see here\n", StandardCharsets.UTF_8);

        int exitCode = runGuard(tempDir, registry);

        assertEquals(0, exitCode, "guard must return zero on a clean tree");
    }

    @Test
    void missingRegistryReturnsUsageErrorCode() throws Exception {
        Path missing = tempDir.resolve("does-not-exist.json");

        int exitCode = runGuard(tempDir, missing);

        assertEquals(2, exitCode,
                "guard must return the documented config-error exit code 2");
    }

    private static int runGuard(Path root, Path registry) throws IOException, InterruptedException {
        Path script = Path.of(GUARD_SCRIPT).toAbsolutePath();
        assertTrue(Files.isRegularFile(script),
                "leak guard script must exist at " + script);

        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                script.toString(),
                "--root", root.toAbsolutePath().toString(),
                "--registry", registry.toAbsolutePath().toString(),
                "--quiet");
        builder.redirectErrorStream(true);
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("leak guard did not finish within 60s");
        }
        return process.exitValue();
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
}
