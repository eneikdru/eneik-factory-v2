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
 * Falsification tests for {@code scripts/entity_leak_guard.py}.
 *
 * <p>The guard is a hard blocking gate. A gate that has only ever been seen to
 * pass is not evidence of anything, so these tests inject a blocked token into
 * a seeded tree and assert that the guard refuses the run.
 *
 * <p>No plaintext blocked name is committed: the fixture token is hashed at
 * test time and only the digest is written to the registry fixture.
 */
class EntityLeakGuardFalsificationTest {

    /**
     * Fixture-only token. It is not a real blocked name and is never written to
     * the repository; it exists solely so the test can compute its digest and
     * prove the guard matches it.
     */
    private static final String FIXTURE_TOKEN = "fixture-blocked-token-7f3a9c";

    private static final String PYTHON = resolvePython();

    @TempDir
    Path tempDir;

    private static String resolvePython() {
        String fromEnv = System.getenv("PYTHON");
        if (fromEnv != null && !fromEnv.isBlank()) {
            return fromEnv;
        }
        return "python3";
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                builder.append(String.format("%02x", b));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private Path writeRegistry(List<String> digests) throws IOException {
        Path registry = tempDir.resolve("blocked_hashes.json");
        StringBuilder json = new StringBuilder("{\n  \"blocked_hashes\": [");
        for (int i = 0; i < digests.size(); i++) {
            if (i > 0) {
                json.append(", ");
            }
            json.append('"').append(digests.get(i)).append('"');
        }
        json.append("]\n}\n");
        Files.writeString(registry, json.toString(), StandardCharsets.UTF_8);
        return registry;
    }

    private Path writeTree(String relativePath, String content) throws IOException {
        Path file = tempDir.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }

    private Path guardScript() {
        Path direct = Path.of("scripts", "entity_leak_guard.py").toAbsolutePath();
        assertTrue(Files.isRegularFile(direct), "guard script missing at " + direct);
        return direct;
    }

    private ProcessResult runGuard(Path root, Path registry, boolean asJson) throws Exception {
        List<String> command = new ArrayList<>();
        command.add(PYTHON);
        command.add(guardScript().toString());
        command.add("--root");
        command.add(root.toString());
        command.add("--registry");
        command.add(registry.toString());
        if (asJson) {
            command.add("--json");
        }

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new AssertionError("guard did not finish within 120s");
        }
        return new ProcessResult(process.exitValue(), output);
    }

    @Test
    void injectedBlockedTokenMakesTheGuardExitNonZero() throws Exception {
        String digest = sha256Hex(FIXTURE_TOKEN);
        Path registry = writeRegistry(List.of(digest));
        writeTree("src/leaky.py", "value = \"" + FIXTURE_TOKEN + "\"\n");

        ProcessResult result = runGuard(tempDir, registry, false);

        assertNotEquals(0, result.exitCode, "guard must refuse a leaking tree");
        assertEquals(1, result.exitCode, "leak must map to exit code 1, not a config error");
        assertTrue(result.output.contains("LEAK DETECTED"), result.output);
    }

    @Test
    void reportNamesOnlyHashPrefixAndPathNeverThePlaintext() throws Exception {
        String digest = sha256Hex(FIXTURE_TOKEN);
        Path registry = writeRegistry(List.of(digest));
        writeTree("src/leaky.py", "value = \"" + FIXTURE_TOKEN + "\"\n");

        ProcessResult result = runGuard(tempDir, registry, true);

        assertNotEquals(0, result.exitCode);
        assertFalse(
                result.output.contains(FIXTURE_TOKEN),
                "report must never echo the plaintext blocked name");
        assertTrue(result.output.contains(digest.substring(0, 12)), result.output);
        assertTrue(result.output.contains("leaky.py"), result.output);
    }

    @Test
    void cleanTreePassesWithZeroMatches() throws Exception {
        Path registry = writeRegistry(List.of(sha256Hex(FIXTURE_TOKEN)));
        writeTree("src/clean.py", "value = \"nothing-to-see-here\"\n");

        ProcessResult result = runGuard(tempDir, registry, true);

        assertEquals(0, result.exitCode, result.output);
        assertTrue(result.output.contains("\"leaked\": false"), result.output);
        assertTrue(result.output.contains("\"matches\": []"), result.output);
    }

    @Test
    void registryContainingPlaintextIsRejectedAsConfigError() throws Exception {
        Path registry = writeRegistry(List.of(FIXTURE_TOKEN));
        writeTree("src/clean.py", "value = 1\n");

        ProcessResult result = runGuard(tempDir, registry, false);

        assertEquals(2, result.exitCode, "a plaintext registry must be a config error");
        assertTrue(result.output.contains("not a SHA-256 hex digest"), result.output);
    }

    @Test
    void missingRegistryIsAConfigErrorNotASilentPass() throws Exception {
        Path missing = tempDir.resolve("does-not-exist.json");
        writeTree("src/clean.py", "value = 1\n");

        ProcessResult result = runGuard(tempDir, missing, false);

        assertEquals(2, result.exitCode, "missing registry must not pass silently");
    }

    @Test
    void emptyRegistryNeverReportsALeak() throws Exception {
        Path registry = writeRegistry(List.of());
        writeTree("src/clean.py", "value = \"" + FIXTURE_TOKEN + "\"\n");

        ProcessResult result = runGuard(tempDir, registry, true);

        assertEquals(0, result.exitCode, result.output);
        assertTrue(result.output.contains("\"registry_size\": 0"), result.output);
    }

    private record ProcessResult(int exitCode, String output) {
    }
}
