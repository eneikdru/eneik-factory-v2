package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration coverage for the registry/audit side of the blind leak guard.
 *
 * <p>These tests drive the real {@code scripts/entity_leak_guard.py} as a
 * subprocess against a fixture tree, so the assertion is on the actual gate
 * (the process exit code and its report) rather than on a mock. A seeded
 * blocked token must produce a blocked outcome; a clean branch must produce an
 * allowed one.
 *
 * <p>The seeded token is a synthetic probe, never a real entity name. Its
 * digest is written into a throwaway registry inside the JUnit temp directory,
 * so nothing plaintext is committed.
 */
class EntityLeakGuardIntegrationTest {

    private static final String INJECTED_TOKEN = "Zz-Injected-Leak-Probe-0042";

    @TempDir
    Path tempDir;

    @Test
    void seededBlockedTokenProducesBlockedOutcome() throws Exception {
        Path registry = writeRegistry(List.of(sha256Hex(INJECTED_TOKEN)));
        Path source = tempDir.resolve("src/Leaky.java");
        Files.createDirectories(source.getParent());
        Files.writeString(
                source,
                "class Leaky {\n    // " + INJECTED_TOKEN + "\n}\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(registry);

        assertEquals(1, result.exitCode(), "a seeded blocked token must block the run");
        assertTrue(result.stdout().contains("Leaky.java:2"), result.stdout());
        assertFalse(result.stdout().contains(INJECTED_TOKEN), "the guard must not print the blocked value");
        assertFalse(result.stderr().contains(INJECTED_TOKEN), "the guard must not print the blocked value");
    }

    @Test
    void cleanBranchProducesAllowedOutcome() throws Exception {
        Path registry = writeRegistry(List.of(sha256Hex(INJECTED_TOKEN)));
        Path source = tempDir.resolve("src/Clean.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "class Clean {}\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(registry);

        assertEquals(0, result.exitCode(), result.stderr());
        assertTrue(result.stdout().contains("CLEAN"), result.stdout());
    }

    @Test
    void malformedRegistryProducesConfigurationError() throws Exception {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(registry, "{\"blocked_hashes\": [\"" + INJECTED_TOKEN + "\"]}", StandardCharsets.UTF_8);

        GuardResult result = runGuard(registry);

        assertEquals(2, result.exitCode(), "a plaintext registry entry must be a configuration error");
        assertFalse(result.stderr().contains(INJECTED_TOKEN), "the guard must not echo the rejected value");
    }

    private Path writeRegistry(List<String> digests) throws IOException {
        Path registry = tempDir.resolve("blocked_hashes.json");
        StringBuilder payload = new StringBuilder("{\"blocked_hashes\": [");
        for (int index = 0; index < digests.size(); index++) {
            if (index > 0) {
                payload.append(", ");
            }
            payload.append('"').append(digests.get(index)).append('"');
        }
        payload.append("]}");
        Files.writeString(registry, payload.toString(), StandardCharsets.UTF_8);
        return registry;
    }

    private GuardResult runGuard(Path registry) throws Exception {
        Path guardScript = Path.of("scripts", "entity_leak_guard.py").toAbsolutePath();
        Assumptions.assumeTrue(Files.isRegularFile(guardScript), "guard script not present in this checkout");

        ProcessBuilder builder = new ProcessBuilder(
                pythonExecutable(),
                guardScript.toString(),
                "--root",
                tempDir.toString(),
                "--registry",
                registry.toString());
        builder.redirectErrorStream(false);
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "guard process did not terminate");
        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    private static String pythonExecutable() {
        String configured = System.getenv("PYTHON");
        return configured == null || configured.isBlank() ? "python3" : configured;
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 is required by the JVM specification", failure);
        }
    }

    private record GuardResult(int exitCode, String stdout, String stderr) {
    }
}
