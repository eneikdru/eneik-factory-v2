package com.eneik.factory.security;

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
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration falsification test for {@code scripts/entity_leak_guard.py}.
 *
 * <p>Seeds a leaking tree, drives the real guard script as a subprocess and
 * asserts the gate refuses the run with a non-zero exit code. The blocked
 * token is generated at test time and only its SHA-256 digest is written to
 * the fixture registry, so no plaintext blocked name exists in the repo.
 */
class EntityLeakGuardIntegrationTest {

    private static final String BLOCKED_TOKEN = "zq-blocked-fixture-token-7f3a";

    @TempDir
    Path tempDir;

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
            throw new IllegalStateException(e);
        }
    }

    private static Path repoRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.isRegularFile(current.resolve("scripts/entity_leak_guard.py"))) {
                return current;
            }
            current = current.getParent();
        }
        return null;
    }

    private Path writeRegistry() throws IOException {
        Path registry = tempDir.resolve("blocked_hashes.json");
        String json = "{\"blocked_hashes\": [\"" + sha256Hex(BLOCKED_TOKEN) + "\"]}";
        Files.writeString(registry, json, StandardCharsets.UTF_8);
        return registry;
    }

    private ProcessResult runGuard(Path root, Path registry, String... extra) throws Exception {
        Path script = repoRoot().resolve("scripts/entity_leak_guard.py");
        List<String> command = new java.util.ArrayList<>();
        command.add("python3");
        command.add(script.toString());
        command.add("--root");
        command.add(root.toString());
        command.add("--registry");
        command.add(registry.toString());
        command.addAll(List.of(extra));

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish in time");
        }
        return new ProcessResult(process.exitValue(), output);
    }

    @Test
    void seededLeakingTreeIsRefusedWithNonZeroExit() throws Exception {
        Assumptions.assumeTrue(repoRoot() != null, "guard script must be present");
        Path registry = writeRegistry();
        Path leak = tempDir.resolve("src/leak.py");
        Files.createDirectories(leak.getParent());
        Files.writeString(leak, "value = '" + BLOCKED_TOKEN + "'\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tempDir, registry);

        assertNotEquals(0, result.exitCode(),
                "guard must refuse a leaking tree with a non-zero exit code");
        assertTrue(result.output().contains("LEAK"),
                "report must name the leak");
        assertTrue(result.output().contains("src/leak.py"),
                "report must name the leaking file path");
        assertFalse(result.output().contains(BLOCKED_TOKEN),
                "report must never print the plaintext blocked token");
    }

    @Test
    void cleanTreePassesWithZeroMatches() throws Exception {
        Assumptions.assumeTrue(repoRoot() != null, "guard script must be present");
        Path registry = writeRegistry();
        Path clean = tempDir.resolve("src/clean.py");
        Files.createDirectories(clean.getParent());
        Files.writeString(clean, "value = 'nothing-to-see'\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tempDir, registry);

        assertEquals(0, result.exitCode(),
                "guard must pass on a clean tree");
        assertTrue(result.output().contains("result: CLEAN"),
                "clean run must report CLEAN");
    }

    private record ProcessResult(int exitCode, String output) {
    }
}
