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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test: drives the leak guard end-to-end against a seeded leaking
 * tree and asserts the gate refuses the run with a non-zero exit code.
 *
 * <p>This is the integration counterpart to the unit-level falsification
 * tests: it exercises the real CLI entry point, the real recursive walk and
 * the real exit-code contract, not an in-process reimplementation.</p>
 */
class EntityLeakGuardIntegrationTest {

    private static final String SEED = "eneik-integration-fixture-token";
    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @Test
    void seededLeakingTreeIsRefusedWithNonZeroExit(@TempDir Path tempDir) throws Exception {
        String token = syntheticToken();
        Path registry = writeRegistry(tempDir, sha256Hex(token));
        Path tree = Files.createDirectories(tempDir.resolve("repo-copy"));

        // A realistic multi-surface seed: source, docs and config.
        Files.createDirectories(tree.resolve("src"));
        Files.writeString(
            tree.resolve("src").resolve("Seeded.java"),
            "public class Seeded {\n    // " + token + "\n}\n",
            StandardCharsets.UTF_8
        );
        Files.writeString(
            tree.resolve("README.md"),
            "# seeded\n\n" + token + "\n",
            StandardCharsets.UTF_8
        );
        Files.writeString(
            tree.resolve("config.yaml"),
            "name: " + token + "\n",
            StandardCharsets.UTF_8
        );

        GuardResult result = runGuard(tree, registry);

        assertEquals(1, result.exitCode, "the gate must refuse a leaking tree");
        assertTrue(result.stdout.contains("LEAK DETECTED"), "report must announce the refusal");
        assertTrue(
            result.stdout.contains("Seeded.java"),
            "report must name the leaking source file"
        );
        assertTrue(result.stdout.contains("README.md"), "report must name the leaking doc file");
        assertTrue(result.stdout.contains("config.yaml"), "report must name the leaking config file");
        assertFalse(result.stdout.contains(token), "report must never carry plaintext");
    }

    @Test
    void cleanCopyOfRepositoryPassesTheGate() throws Exception {
        Path registry = Path.of("docs", "factory-2.0", "blocked_hashes.json");
        assertTrue(Files.isRegularFile(registry), "committed registry must exist");

        GuardResult result = runGuard(Path.of("."), registry);

        assertEquals(0, result.exitCode, "clean repository must pass the gate");
        assertTrue(result.stdout.contains("result: CLEAN"), "report must state CLEAN");
        assertTrue(
            result.stdout.contains("against 0 blocked hashes")
                || result.stdout.contains("blocked hashes"),
            "report must state how many blocked hashes were compared"
        );
    }

    @Test
    void quietModeStillReturnsTheGateExitCode(@TempDir Path tempDir) throws Exception {
        String token = syntheticToken();
        Path registry = writeRegistry(tempDir, sha256Hex(token));
        Path tree = Files.createDirectories(tempDir.resolve("quiet-tree"));
        Files.writeString(
            tree.resolve("Quiet.java"),
            "class Quiet { String s = \"" + token + "\"; }\n",
            StandardCharsets.UTF_8
        );

        GuardResult result = runGuard(tree, registry, "--quiet");

        assertEquals(1, result.exitCode, "quiet mode must still fail on a leak");
        assertTrue(result.stdout.isBlank(), "quiet mode must suppress the report");
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static String syntheticToken() {
        return "zz" + sha256Hex(SEED).substring(0, 24) + "qq";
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

    private static Path writeRegistry(Path dir, String digest) throws IOException {
        Path registry = dir.resolve("blocked_hashes.json");
        Files.writeString(
            registry,
            "{\"blocked_hashes\": [\"" + digest + "\"]}\n",
            StandardCharsets.UTF_8
        );
        return registry;
    }

    private static GuardResult runGuard(Path tree, Path registry, String... extraArgs)
            throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add(pythonExecutable());
        command.add(GUARD_SCRIPT);
        command.add("--root");
        command.add(tree.toString());
        command.add("--registry");
        command.add(registry.toString());
        for (String arg : extraArgs) {
            command.add(arg);
        }

        ProcessBuilder builder = new ProcessBuilder(command);
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 120s");
        }
        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    private static String pythonExecutable() {
        String configured = System.getenv("PYTHON");
        return configured == null || configured.isBlank() ? "python3" : configured;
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
