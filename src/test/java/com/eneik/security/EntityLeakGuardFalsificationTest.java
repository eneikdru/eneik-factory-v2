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
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the blind SHA-256 leak guard.
 *
 * <p>Popper D008: a guard that only ever passes proves nothing. Each test here
 * deliberately injects a defect and asserts the guard refuses. The blocked
 * digest is computed at test time from a synthetic fixture token, so no
 * plaintext blocked name is ever committed to the repository (AC4).
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD = "scripts/entity_leak_guard.py";

    /** Synthetic fixture token; hashed in-test, never registered as a real name. */
    private static final String INJECTED_TOKEN = "zzq-fixture-blocked-token-7f3a";

    @Test
    void injectedBlockedTokenProducesNonZeroExitAndHashOnlyReport(@TempDir Path tempDir) throws Exception {
        Path registry = writeRegistry(tempDir, Set.of(sha256Hex(INJECTED_TOKEN)));
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path leaking = tree.resolve("Leaking.java");
        Files.writeString(leaking, "class Leaking { String s = \"" + INJECTED_TOKEN + "\"; }\n", StandardCharsets.UTF_8);

        GuardRun run = runGuard(tree, registry);

        assertEquals(1, run.exitCode(), "guard must refuse a tree containing a blocked token");
        assertTrue(run.stdout().contains("LEAK"), "report must name the leak");
        assertTrue(run.stdout().contains("Leaking.java"), "report must name the file path");
        assertTrue(run.stdout().contains("hash_prefix="), "report must name the hash prefix");
        assertFalse(run.stdout().contains(INJECTED_TOKEN), "report must never print the plaintext token");
        assertFalse(run.stderr().contains(INJECTED_TOKEN), "stderr must never print the plaintext token");
    }

    @Test
    void cleanTreeProducesZeroExit(@TempDir Path tempDir) throws Exception {
        Path registry = writeRegistry(tempDir, Set.of(sha256Hex(INJECTED_TOKEN)));
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("Clean.java"), "class Clean { int x = 1; }\n", StandardCharsets.UTF_8);

        GuardRun run = runGuard(tree, registry);

        assertEquals(0, run.exitCode(), "guard must pass a tree with no blocked token");
        assertTrue(run.stdout().contains("result: CLEAN"), "report must state CLEAN");
    }

    @Test
    void registryRejectsPlaintextEntry(@TempDir Path tempDir) throws Exception {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + INJECTED_TOKEN + "\"]}\n",
                StandardCharsets.UTF_8);
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("Clean.java"), "class Clean {}\n", StandardCharsets.UTF_8);

        GuardRun run = runGuard(tree, registry);

        assertEquals(2, run.exitCode(), "a registry holding plaintext must be a usage/config error");
        assertFalse(run.stdout().contains(INJECTED_TOKEN), "stdout must never echo the plaintext entry");
        assertFalse(run.stderr().contains(INJECTED_TOKEN), "stderr must never echo the plaintext entry");
    }

    @Test
    void missingRegistryIsAConfigError(@TempDir Path tempDir) throws Exception {
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("Clean.java"), "class Clean {}\n", StandardCharsets.UTF_8);
        Path absent = tempDir.resolve("does-not-exist.json");

        GuardRun run = runGuard(tree, absent);

        assertEquals(2, run.exitCode(), "a missing registry must be a usage/config error");
    }

    @Test
    void hashComparisonIsStableAndCaseNormalised(@TempDir Path tempDir) throws Exception {
        String digest = sha256Hex(INJECTED_TOKEN);
        Path upper = writeRegistry(tempDir.resolve("upper"), Set.of(digest.toUpperCase()));
        Path lower = writeRegistry(tempDir.resolve("lower"), Set.of(digest));
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("Leaking.java"), "class Leaking { String s = \"" + INJECTED_TOKEN + "\"; }\n", StandardCharsets.UTF_8);

        assertEquals(1, runGuard(tree, upper).exitCode(), "uppercase registry digest must still match");
        assertEquals(1, runGuard(tree, lower).exitCode(), "lowercase registry digest must match");
        assertNotEquals(digest, sha256Hex(INJECTED_TOKEN + "x"), "digest must be sensitive to input");
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private static Path writeRegistry(Path dir, Set<String> digests) throws IOException {
        Files.createDirectories(dir);
        Path registry = dir.resolve("blocked_hashes.json");
        StringBuilder json = new StringBuilder("{\"blocked_hashes\": [");
        boolean first = true;
        for (String digest : digests) {
            if (!first) {
                json.append(", ");
            }
            json.append('"').append(digest).append('"');
            first = false;
        }
        json.append("]}\n");
        Files.writeString(registry, json.toString(), StandardCharsets.UTF_8);
        return registry;
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the JVM specification", e);
        }
    }

    private static GuardRun runGuard(Path tree, Path registry) throws IOException, InterruptedException {
        Path python = resolvePython();
        ProcessBuilder builder = new ProcessBuilder(
                python.toString(),
                GUARD,
                "--root", tree.toString(),
                "--registry", registry.toString());
        builder.directory(Path.of("").toAbsolutePath().toFile());
        builder.redirectErrorStream(false);
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.waitFor();
        return new GuardRun(exit, stdout, stderr);
    }

    private static Path resolvePython() {
        List<String> candidates = List.of("python3", "python");
        for (String candidate : candidates) {
            try {
                Process probe = new ProcessBuilder(candidate, "--version").redirectErrorStream(true).start();
                if (probe.waitFor() == 0) {
                    return Path.of(candidate);
                }
            } catch (IOException | InterruptedException ignored) {
                // try the next candidate
            }
        }
        throw new IllegalStateException("no python interpreter available for the leak-guard test");
    }

    private record GuardRun(int exitCode, String stdout, String stderr) {
    }
}
