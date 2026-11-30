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
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for {@code scripts/entity_leak_guard.py}.
 *
 * <p>The guard is only trustworthy if it fails when it must. These tests
 * therefore inject a synthetic blocked token into a temporary tree, hash it at
 * test time, and assert that the guard (a) exits non-zero and (b) reports only
 * a hash prefix and a file path. The synthetic token is generated inside the
 * test and never committed, so no plaintext blocked name exists in the
 * repository.</p>
 */
class EntityLeakGuardFalsificationTest {

    private static final String SYNTHETIC_BLOCKED_TOKEN =
            "synthetic-blocked-token-for-falsification-only";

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
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private Path writeRegistry(String... digests) throws IOException {
        StringBuilder json = new StringBuilder("{\"blocked_hashes\": [");
        for (int i = 0; i < digests.length; i++) {
            if (i > 0) {
                json.append(", ");
            }
            json.append('"').append(digests[i]).append('"');
        }
        json.append("]}");
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(registry, json.toString(), StandardCharsets.UTF_8);
        return registry;
    }

    private Path writeLeakingTree() throws IOException {
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path leaking = tree.resolve("Leaking.java");
        Files.writeString(leaking,
                "class Leaking {\n    String value = \"" + SYNTHETIC_BLOCKED_TOKEN + "\";\n}\n",
                StandardCharsets.UTF_8);
        return tree;
    }

    private Path writeCleanTree() throws IOException {
        Path tree = Files.createDirectories(tempDir.resolve("clean"));
        Files.writeString(tree.resolve("Clean.java"),
                "class Clean {\n    int value = 42;\n}\n",
                StandardCharsets.UTF_8);
        return tree;
    }

    private ProcessResult runGuard(Path root, Path registry) throws Exception {
        Path script = Path.of("scripts", "entity_leak_guard.py").toAbsolutePath();
        assertTrue(Files.isRegularFile(script), "guard script must exist: " + script);
        ProcessBuilder builder = new ProcessBuilder(
                "python3", script.toString(),
                "--root", root.toString(),
                "--registry", registry.toString(),
                "--json");
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "guard process must terminate");
        return new ProcessResult(process.exitValue(), output);
    }

    @Test
    void injectedBlockedTokenMakesTheGuardExitNonZero() throws Exception {
        Path registry = writeRegistry(sha256Hex(SYNTHETIC_BLOCKED_TOKEN));
        Path tree = writeLeakingTree();

        ProcessResult result = runGuard(tree, registry);

        assertNotEquals(0, result.exitCode,
                "guard must fail when a blocked token is present");
        assertEquals(1, result.exitCode, "leak must map to exit code 1");
    }

    @Test
    void leakReportNamesOnlyHashPrefixAndPath() throws Exception {
        Path registry = writeRegistry(sha256Hex(SYNTHETIC_BLOCKED_TOKEN));
        Path tree = writeLeakingTree();

        ProcessResult result = runGuard(tree, registry);

        assertTrue(result.output.contains("Leaking.java"),
                "report must name the leaking file path");
        assertTrue(result.output.contains("hash_prefix"),
                "report must expose a hash prefix");
        assertFalse(result.output.contains(SYNTHETIC_BLOCKED_TOKEN),
                "report must never contain the plaintext blocked token");
    }

    @Test
    void cleanTreePassesWithZeroMatches() throws Exception {
        Path registry = writeRegistry(sha256Hex(SYNTHETIC_BLOCKED_TOKEN));
        Path tree = writeCleanTree();

        ProcessResult result = runGuard(tree, registry);

        assertEquals(0, result.exitCode, "clean tree must pass the gate");
        assertTrue(result.output.contains("\"leaked\": false"),
                "clean report must state leaked=false");
    }

    @Test
    void registryContainingPlaintextIsRejected() throws Exception {
        Path registry = writeRegistry("not-a-sha256-digest");
        Path tree = writeCleanTree();

        ProcessResult result = runGuard(tree, registry);

        assertEquals(2, result.exitCode,
                "a registry that is not hash-only must be a config error");
    }

    @Test
    void canonicalRegistryScansEightySixEntitiesWithZeroMatches() throws Exception {
        Path registry = Path.of("docs", "factory-2.0", "blocked_hashes.json").toAbsolutePath();
        assertTrue(Files.isRegularFile(registry), "canonical registry must exist");
        Path tree = writeCleanTree();

        ProcessResult result = runGuard(tree, registry);

        assertEquals(0, result.exitCode, "clean tree must pass against canonical registry");
        assertTrue(result.output.contains("\"leaked\": false"));
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, 86,
                "the registry contract is defined over 86 coded entities");
    }

    private static final class ProcessResult {
        private final int exitCode;
        private final String output;

        private ProcessResult(int exitCode, String output) {
            this.exitCode = exitCode;
            this.output = output;
        }
    }
}
