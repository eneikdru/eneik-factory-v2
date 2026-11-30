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
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification suite for {@code scripts/entity_leak_guard.py}.
 *
 * <p>These tests deliberately try to break the guard rather than confirm it
 * works on a clean tree. Each test seeds a temporary fixture tree with a
 * synthetic blocked token, computes its SHA-256 digest at runtime, and asserts
 * that the guard refuses the tree with a non-zero exit code and a report that
 * names only the hash prefix and file path.
 *
 * <p>No plaintext blocked name is ever written into the repository: the
 * synthetic token is generated inside the test and only its digest is handed
 * to the guard's registry fixture.
 */
class EntityLeakGuardTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    /** Synthetic token used only inside temporary fixtures, never committed. */
    private static final String SYNTHETIC_BLOCKED_TOKEN = "Zq7SyntheticBlockedToken9Xr";

    @TempDir
    Path tempDir;

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 unavailable", failure);
        }
    }

    private Path writeRegistry(List<String> digests) throws IOException {
        StringBuilder json = new StringBuilder();
        json.append("{\"blocked_hashes\": [");
        for (int i = 0; i < digests.size(); i++) {
            if (i > 0) {
                json.append(", ");
            }
            json.append('"').append(digests.get(i)).append('"');
        }
        json.append("]}");
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.write(registry, json.toString().getBytes(StandardCharsets.UTF_8));
        return registry;
    }

    private Path writeFile(String relativePath, String content) throws IOException {
        Path target = tempDir.resolve(relativePath);
        Files.createDirectories(target.getParent());
        Files.write(target, content.getBytes(StandardCharsets.UTF_8));
        return target;
    }

    private static Path repositoryRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.isRegularFile(current.resolve(GUARD_SCRIPT))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("could not locate repository root containing " + GUARD_SCRIPT);
    }

    private static String pythonExecutable() {
        String configured = System.getenv("PYTHON");
        return configured == null || configured.isBlank() ? "python3" : configured;
    }

    private static final class GuardResult {
        final int exitCode;
        final String stdout;
        final String stderr;

        GuardResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }

    private GuardResult runGuard(Path root, Path registry) throws IOException, InterruptedException {
        Path script = repositoryRoot().resolve(GUARD_SCRIPT);
        List<String> command = new ArrayList<>();
        command.add(pythonExecutable());
        command.add(script.toString());
        command.add("--root");
        command.add(root.toString());
        command.add("--registry");
        command.add(registry.toString());
        command.add("--json");

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(repositoryRoot().toFile());
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "guard process did not finish in time");
        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    // ------------------------------------------------------------------
    // Unit-level: hash comparison
    // ------------------------------------------------------------------

    @Test
    void injectedBlockedTokenProducesNonZeroExitAndHashOnlyReport() throws Exception {
        String digest = sha256Hex(SYNTHETIC_BLOCKED_TOKEN);
        Path registry = writeRegistry(List.of(digest));
        writeFile("src/leaky/Leak.java", "class Leak { String s = \"" + SYNTHETIC_BLOCKED_TOKEN + "\"; }\n");

        GuardResult result = runGuard(tempDir, registry);

        assertEquals(1, result.exitCode, "guard must refuse a tree containing a blocked token");
        assertTrue(result.stdout.contains("LEAK DETECTED"), "report must announce the leak");
        assertTrue(result.stdout.contains(digest.substring(0, 12)),
                "report must name the hash prefix");
        assertTrue(result.stdout.contains("Leak.java"), "report must name the offending file path");
        assertFalse(result.stdout.contains(SYNTHETIC_BLOCKED_TOKEN),
                "report must never echo the plaintext blocked token");
    }

    @Test
    void cleanTreePassesWithZeroMatches() throws Exception {
        String digest = sha256Hex(SYNTHETIC_BLOCKED_TOKEN);
        Path registry = writeRegistry(List.of(digest));
        writeFile("src/clean/Clean.java", "class Clean { int x = 1; }\n");

        GuardResult result = runGuard(tempDir, registry);

        assertEquals(0, result.exitCode, "clean tree must pass the gate");
        assertTrue(result.stdout.contains("result: CLEAN"), "report must state CLEAN");
        assertFalse(result.stdout.contains("LEAK DETECTED"), "clean tree must not report a leak");
    }

    @Test
    void emptyRegistryNeverMatchesAnyToken() throws Exception {
        Path registry = writeRegistry(List.of());
        writeFile("src/clean/Clean.java", "class Clean { String s = \"" + SYNTHETIC_BLOCKED_TOKEN + "\"; }\n");

        GuardResult result = runGuard(tempDir, registry);

        assertEquals(0, result.exitCode, "an empty registry cannot match anything");
    }

    @Test
    void registryRejectsPlaintextEntryWithConfigErrorExitCode() throws Exception {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.write(registry,
                ("{\"blocked_hashes\": [\"" + SYNTHETIC_BLOCKED_TOKEN + "\"]}")
                        .getBytes(StandardCharsets.UTF_8));
        writeFile("src/clean/Clean.java", "class Clean { int x = 1; }\n");

        GuardResult result = runGuard(tempDir, registry);

        assertEquals(2, result.exitCode, "a plaintext registry entry must be a config error");
        assertFalse(result.stdout.contains(SYNTHETIC_BLOCKED_TOKEN),
                "the guard must not echo the rejected plaintext entry");
    }

    @Test
    void missingRegistryIsAConfigErrorNotASilentPass() throws Exception {
        Path missing = tempDir.resolve("does-not-exist.json");
        writeFile("src/clean/Clean.java", "class Clean { int x = 1; }\n");

        GuardResult result = runGuard(tempDir, missing);

        assertEquals(2, result.exitCode, "a missing registry must fail closed");
        assertNotEquals(0, result.exitCode, "a missing registry must never look clean");
    }

    @Test
    void blockedTokenInNonCodeSurfaceIsStillCaught() throws Exception {
        String digest = sha256Hex(SYNTHETIC_BLOCKED_TOKEN);
        Path registry = writeRegistry(List.of(digest));
        writeFile("docs/notes.md", "# Notes\n\nvalue: " + SYNTHETIC_BLOCKED_TOKEN + "\n");

        GuardResult result = runGuard(tempDir, registry);

        assertEquals(1, result.exitCode, "the same implementation must cover docs surfaces");
        assertTrue(result.stdout.contains("notes.md"), "report must name the offending file path");
    }
}
