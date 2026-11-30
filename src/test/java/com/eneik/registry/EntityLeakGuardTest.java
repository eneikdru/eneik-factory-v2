package com.eneik.registry;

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
 * <p>The guard is only proven when it is shown to fail on a deliberately
 * injected leak. Each test seeds a synthetic blocked token into a temporary
 * tree, computes its digest at test time, and asserts the guard refuses the
 * tree with a non-zero exit code and a report that names only the hash prefix
 * and the file path.
 *
 * <p>No plaintext blocked name is committed to the repository: the token is
 * generated inside the test and only its digest ever reaches the registry
 * fixture.
 */
class EntityLeakGuardTest {

    private static final String SYNTHETIC_BLOCKED_TOKEN = "zzq-synthetic-blocked-token-91fbd29e";

    @Test
    void injectedBlockedTokenIsDetectedWithNonZeroExit(@TempDir Path tempDir) throws Exception {
        Path registry = writeRegistry(tempDir, List.of(sha256Hex(SYNTHETIC_BLOCKED_TOKEN)));
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(
                tree.resolve("leaking.md"),
                "harmless preamble\n" + SYNTHETIC_BLOCKED_TOKEN + "\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(1, result.exitCode, "guard must refuse a leaking tree");
        assertTrue(result.stdout.contains("LEAK"), "report must name the leak");
        assertTrue(result.stdout.contains("leaking.md"), "report must name the file path");
        assertTrue(
                result.stdout.contains(sha256Hex(SYNTHETIC_BLOCKED_TOKEN).substring(0, 12)),
                "report must name the hash prefix");
    }

    @Test
    void reportNeverContainsPlaintextBlockedName(@TempDir Path tempDir) throws Exception {
        Path registry = writeRegistry(tempDir, List.of(sha256Hex(SYNTHETIC_BLOCKED_TOKEN)));
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(
                tree.resolve("leaking.txt"),
                SYNTHETIC_BLOCKED_TOKEN + "\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertFalse(
                result.stdout.contains(SYNTHETIC_BLOCKED_TOKEN),
                "report must never echo the plaintext blocked name");
        assertFalse(
                result.stderr.contains(SYNTHETIC_BLOCKED_TOKEN),
                "stderr must never echo the plaintext blocked name");
    }

    @Test
    void cleanTreePassesWithZeroExit(@TempDir Path tempDir) throws Exception {
        Path registry = writeRegistry(tempDir, List.of(sha256Hex(SYNTHETIC_BLOCKED_TOKEN)));
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("clean.md"), "nothing to see here\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(0, result.exitCode, "clean tree must pass the gate");
        assertTrue(result.stdout.contains("CLEAN"), "report must state CLEAN");
    }

    @Test
    void registryRejectsPlaintextEntry(@TempDir Path tempDir) throws Exception {
        Path registry = writeRegistry(tempDir, List.of("not-a-hash"));
        Path tree = Files.createDirectories(tempDir.resolve("tree"));

        GuardResult result = runGuard(tree, registry);

        assertEquals(2, result.exitCode, "malformed registry must be a config error");
    }

    @Test
    void missingRegistryIsAConfigError(@TempDir Path tempDir) throws Exception {
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path missing = tempDir.resolve("does-not-exist.json");

        GuardResult result = runGuard(tree, missing);

        assertEquals(2, result.exitCode);
    }

    @Test
    void jsonReportCarriesOnlyHashPrefixAndPath(@TempDir Path tempDir) throws Exception {
        Path registry = writeRegistry(tempDir, List.of(sha256Hex(SYNTHETIC_BLOCKED_TOKEN)));
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("leaking.json"), SYNTHETIC_BLOCKED_TOKEN, StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry, "--json");

        assertEquals(1, result.exitCode);
        assertTrue(result.stdout.contains("hash_prefix"));
        assertTrue(result.stdout.contains("leaking.json"));
        assertFalse(result.stdout.contains(SYNTHETIC_BLOCKED_TOKEN));
    }

    @Test
    void distinctTokensProduceDistinctDigests() {
        assertNotEquals(sha256Hex("alpha"), sha256Hex("beta"));
        assertEquals(64, sha256Hex(SYNTHETIC_BLOCKED_TOKEN).length());
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static Path writeRegistry(Path dir, List<String> digests) throws IOException {
        StringBuilder json = new StringBuilder("{\"blocked_hashes\": [");
        for (int i = 0; i < digests.size(); i++) {
            if (i > 0) {
                json.append(", ");
            }
            json.append('"').append(digests.get(i)).append('"');
        }
        json.append("]}");
        Path registry = dir.resolve("blocked_hashes.json");
        Files.writeString(registry, json.toString(), StandardCharsets.UTF_8);
        return registry;
    }

    private static GuardResult runGuard(Path root, Path registry, String... extraArgs) throws Exception {
        Path script = locateGuardScript();
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toString());
        command.add("--root");
        command.add(root.toString());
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
            throw new IllegalStateException("entity_leak_guard did not finish within 60s");
        }
        return new GuardResult(process.exitValue(), stdout, stderr);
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
        throw new IllegalStateException("scripts/entity_leak_guard.py not found from " + Path.of("").toAbsolutePath());
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException exc) {
            throw new IllegalStateException("SHA-256 unavailable", exc);
        }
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
