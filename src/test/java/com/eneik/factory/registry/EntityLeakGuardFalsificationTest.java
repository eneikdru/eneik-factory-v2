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
 * <p>Each test actively constructs the failure condition the guard exists to
 * catch: a synthetic blocked token is hashed, injected into a temporary
 * registry, and planted in a seeded tree. The guard must then exit non-zero
 * and name only the hash prefix and the file path.</p>
 *
 * <p>No plaintext blocked name is committed to the repository. The synthetic
 * token is derived deterministically from a fixed seed string at test time,
 * so the suite is reproducible and never depends on a real name existing in
 * the tree.</p>
 */
class EntityLeakGuardFalsificationTest {

    /** Fixed seed: the token is deterministic, never random. */
    private static final String SEED = "eneik-falsification-fixture-token";

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @Test
    void injectedBlockedTokenProducesNonZeroExitAndHashOnlyReport(@TempDir Path tempDir)
            throws Exception {
        String token = syntheticToken();
        Path registry = writeRegistry(tempDir, sha256Hex(token));
        Path tree = Files.createDirectories(tempDir.resolve("seeded-tree"));
        Path leakingFile = tree.resolve("LeakingFixture.java");
        Files.writeString(
            leakingFile,
            "class LeakingFixture {\n    String value = \"" + token + "\";\n}\n",
            StandardCharsets.UTF_8
        );

        GuardResult result = runGuard(tree, registry);

        assertNotEquals(0, result.exitCode, "guard must fail on an injected blocked token");
        assertEquals(1, result.exitCode, "leak must be reported as exit code 1");
        assertTrue(result.stdout.contains("LEAK DETECTED"), "report must announce the leak");
        assertTrue(
            result.stdout.contains(sha256Hex(token).substring(0, 12)),
            "report must name the hash prefix"
        );
        assertTrue(
            result.stdout.contains(leakingFile.toString()),
            "report must name the leaking file path"
        );
        assertFalse(
            result.stdout.contains(token),
            "report must never contain the plaintext blocked token"
        );
    }

    @Test
    void cleanTreePassesWithZeroMatches(@TempDir Path tempDir) throws Exception {
        String token = syntheticToken();
        Path registry = writeRegistry(tempDir, sha256Hex(token));
        Path tree = Files.createDirectories(tempDir.resolve("clean-tree"));
        Files.writeString(
            tree.resolve("CleanFixture.java"),
            "class CleanFixture {\n    int value = 42;\n}\n",
            StandardCharsets.UTF_8
        );

        GuardResult result = runGuard(tree, registry);

        assertEquals(0, result.exitCode, "clean tree must pass the gate");
        assertTrue(result.stdout.contains("result: CLEAN"), "report must state CLEAN");
        assertFalse(result.stdout.contains("LEAK "), "clean run must emit no leak lines");
    }

    @Test
    void registryContainingPlaintextIsRejectedAsConfigError(@TempDir Path tempDir)
            throws Exception {
        Path registry = tempDir.resolve("plaintext-registry.json");
        Files.writeString(
            registry,
            "{\"blocked_hashes\": [\"" + syntheticToken() + "\"]}\n",
            StandardCharsets.UTF_8
        );
        Path tree = Files.createDirectories(tempDir.resolve("any-tree"));

        GuardResult result = runGuard(tree, registry);

        assertEquals(2, result.exitCode, "a non-digest registry entry must be a config error");
        assertTrue(
            result.stderr.contains("not a SHA-256 hex digest"),
            "config error must explain the rejection"
        );
    }

    @Test
    void missingRegistryIsAConfigErrorNotASilentPass(@TempDir Path tempDir) throws Exception {
        Path tree = Files.createDirectories(tempDir.resolve("any-tree"));
        Path missing = tempDir.resolve("does-not-exist.json");

        GuardResult result = runGuard(tree, missing);

        assertEquals(2, result.exitCode, "missing registry must not be treated as clean");
        assertTrue(result.stderr.contains("registry not found"), "error must name the cause");
    }

    @Test
    void jsonReportCarriesNoPlaintextAndCountsTheLeak(@TempDir Path tempDir) throws Exception {
        String token = syntheticToken();
        Path registry = writeRegistry(tempDir, sha256Hex(token));
        Path tree = Files.createDirectories(tempDir.resolve("json-tree"));
        Files.writeString(
            tree.resolve("notes.md"),
            "# fixture\n\nvalue: " + token + "\n",
            StandardCharsets.UTF_8
        );

        GuardResult result = runGuard(tree, registry, "--json");

        assertEquals(1, result.exitCode);
        assertTrue(result.stdout.contains("\"leaked\": true"), "JSON report must flag the leak");
        assertTrue(result.stdout.contains("\"hash_prefix\""), "JSON report must carry hash prefixes");
        assertFalse(result.stdout.contains(token), "JSON report must never carry plaintext");
    }

    @Test
    void committedRegistryHoldsOnlyDigests() throws Exception {
        Path registry = Path.of("docs", "factory-2.0", "blocked_hashes.json");
        assertTrue(Files.isRegularFile(registry), "committed registry must exist");
        String content = Files.readString(registry, StandardCharsets.UTF_8);
        assertFalse(
            content.contains(syntheticToken()),
            "committed registry must not contain the fixture token"
        );
        assertTrue(
            content.contains("blocked_hashes"),
            "committed registry must declare the blocked_hashes key"
        );
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** Deterministic synthetic token: same seed always yields the same token. */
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
        builder.redirectErrorStream(false);
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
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
