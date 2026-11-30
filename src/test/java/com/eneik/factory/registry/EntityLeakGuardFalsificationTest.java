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
 * <p>The guard is only trustworthy if it fails when it must. These tests
 * deliberately seed a leaking tree and assert a non-zero exit code plus a
 * report that names only the hash prefix and file path. The blocked token is
 * synthesised inside the test and hashed at runtime, so no plaintext blocked
 * name is ever committed to the repository.</p>
 */
class EntityLeakGuardFalsificationTest {

    private static final String SYNTHETIC_BLOCKED_TOKEN = "Zq7SyntheticBlockedToken9X";

    @Test
    void injectedBlockedTokenProducesNonZeroExitAndHashOnlyReport(@TempDir Path tempDir)
            throws IOException, InterruptedException {
        Path registry = writeRegistry(tempDir, List.of(sha256Hex(SYNTHETIC_BLOCKED_TOKEN)));
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path leakingFile = tree.resolve("Leaking.java");
        Files.writeString(
                leakingFile,
                "class Leaking {\n    String name = \"" + SYNTHETIC_BLOCKED_TOKEN + "\";\n}\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(1, result.exitCode, "guard must fail on an injected blocked token");
        assertTrue(result.stdout.contains("LEAK"), "report must flag the leak");
        assertTrue(
                result.stdout.contains(leakingFile.toString()),
                "report must name the leaking file path");
        assertTrue(
                result.stdout.contains(sha256Hex(SYNTHETIC_BLOCKED_TOKEN).substring(0, 12)),
                "report must name the hash prefix");
        assertFalse(
                result.stdout.contains(SYNTHETIC_BLOCKED_TOKEN),
                "report must never print the plaintext blocked token");
        assertFalse(
                result.stderr.contains(SYNTHETIC_BLOCKED_TOKEN),
                "stderr must never print the plaintext blocked token");
    }

    @Test
    void cleanTreeExitsZero(@TempDir Path tempDir) throws IOException, InterruptedException {
        Path registry = writeRegistry(tempDir, List.of(sha256Hex(SYNTHETIC_BLOCKED_TOKEN)));
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(
                tree.resolve("Clean.java"),
                "class Clean {\n    String name = \"nothing-to-see\";\n}\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(0, result.exitCode, "clean tree must pass the gate");
        assertTrue(result.stdout.contains("CLEAN"), "report must state CLEAN");
        assertFalse(result.stdout.contains("LEAK"), "clean report must not flag a leak");
    }

    @Test
    void plaintextRegistryEntryIsRejectedAsConfigError(@TempDir Path tempDir)
            throws IOException, InterruptedException {
        Path registry = writeRegistry(tempDir, List.of(SYNTHETIC_BLOCKED_TOKEN));
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("Clean.java"), "class Clean {}\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(2, result.exitCode, "a non-digest registry entry must be a config error");
        assertFalse(
                result.stderr.contains(SYNTHETIC_BLOCKED_TOKEN),
                "config error must not echo the plaintext entry");
    }

    @Test
    void missingRegistryIsAConfigError(@TempDir Path tempDir) throws IOException, InterruptedException {
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("Clean.java"), "class Clean {}\n", StandardCharsets.UTF_8);
        Path missing = tempDir.resolve("does-not-exist.json");

        GuardResult result = runGuard(tree, missing);

        assertEquals(2, result.exitCode, "missing registry must be a config error");
    }

    @Test
    void jsonReportCarriesNoPlaintext(@TempDir Path tempDir) throws IOException, InterruptedException {
        Path registry = writeRegistry(tempDir, List.of(sha256Hex(SYNTHETIC_BLOCKED_TOKEN)));
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(
                tree.resolve("Leaking.md"),
                "# note\n" + SYNTHETIC_BLOCKED_TOKEN + "\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry, "--json");

        assertEquals(1, result.exitCode);
        assertTrue(result.stdout.contains("\"leaked\": true"), "JSON report must mark leaked=true");
        assertTrue(result.stdout.contains("hash_prefix"), "JSON report must carry hash_prefix");
        assertFalse(
                result.stdout.contains(SYNTHETIC_BLOCKED_TOKEN),
                "JSON report must never print the plaintext blocked token");
    }

    @Test
    void hashComparisonIsStableAndCaseInsensitiveOnRegistryLoad(@TempDir Path tempDir)
            throws IOException, InterruptedException {
        String digest = sha256Hex(SYNTHETIC_BLOCKED_TOKEN);
        Path registry = writeRegistry(tempDir, List.of(digest.toUpperCase()));
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(
                tree.resolve("Leaking.java"),
                "class Leaking { String s = \"" + SYNTHETIC_BLOCKED_TOKEN + "\"; }\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(1, result.exitCode, "uppercase registry digest must still match");
        assertNotEquals(0, result.exitCode);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static Path writeRegistry(Path dir, List<String> entries) throws IOException {
        Path registry = dir.resolve("blocked_hashes.json");
        StringBuilder json = new StringBuilder("{\n  \"blocked_hashes\": [\n");
        List<String> quoted = new ArrayList<>();
        for (String entry : entries) {
            quoted.add("    \"" + entry + "\"");
        }
        json.append(String.join(",\n", quoted));
        json.append("\n  ]\n}\n");
        Files.writeString(registry, json.toString(), StandardCharsets.UTF_8);
        return registry;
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
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static GuardResult runGuard(Path root, Path registry, String... extraArgs)
            throws IOException, InterruptedException {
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
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    private static Path locateGuardScript() {
        Path direct = Path.of("scripts", "entity_leak_guard.py").toAbsolutePath();
        if (Files.isRegularFile(direct)) {
            return direct;
        }
        Path parent = Path.of("..", "scripts", "entity_leak_guard.py").toAbsolutePath();
        if (Files.isRegularFile(parent)) {
            return parent;
        }
        throw new IllegalStateException(
                "scripts/entity_leak_guard.py not found from working directory "
                        + Path.of("").toAbsolutePath());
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
