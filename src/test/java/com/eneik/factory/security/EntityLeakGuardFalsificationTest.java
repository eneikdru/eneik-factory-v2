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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification suite for the blind SHA-256 entity leak guard.
 *
 * <p>These tests deliberately try to make the gate fail when it must: a blocked
 * token is injected into a fixture tree and the guard is required to return a
 * non-zero exit code and to report only the hash prefix and file path. A clean
 * tree is required to return zero. The blocked token is never committed as
 * plaintext: the fixture token is a synthetic string whose SHA-256 digest is
 * computed at test time and written into a temporary registry.
 */
class EntityLeakGuardFalsificationTest {

    /** Synthetic fixture token; not a real blocked name, only a test input. */
    private static final String FIXTURE_TOKEN = "fixture-blocked-token-7c7ada6f";

    private static final String CLEAN_TOKEN = "harmless-fixture-token";

    private static Path guardScript() {
        Path direct = Path.of("scripts", "entity_leak_guard.py");
        if (Files.isRegularFile(direct)) {
            return direct.toAbsolutePath();
        }
        Path parent = Path.of("..", "scripts", "entity_leak_guard.py");
        if (Files.isRegularFile(parent)) {
            return parent.toAbsolutePath();
        }
        throw new IllegalStateException("scripts/entity_leak_guard.py not found from " + Path.of("").toAbsolutePath());
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static Path writeRegistry(Path dir, List<String> digests) throws IOException {
        StringBuilder json = new StringBuilder();
        json.append("{\"blocked_hashes\": [");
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

    private static Path writeLeakingTree(Path root) throws IOException {
        Path nested = root.resolve("src").resolve("nested");
        Files.createDirectories(nested);
        Files.writeString(
                nested.resolve("Leaking.java"),
                "class Leaking {\n    String value = \"" + FIXTURE_TOKEN + "\";\n}\n",
                StandardCharsets.UTF_8);
        Files.writeString(
                root.resolve("README.md"),
                "# clean file\nno blocked token here\n",
                StandardCharsets.UTF_8);
        return root;
    }

    private static Path writeCleanTree(Path root) throws IOException {
        Path nested = root.resolve("src");
        Files.createDirectories(nested);
        Files.writeString(
                nested.resolve("Clean.java"),
                "class Clean {\n    String value = \"" + CLEAN_TOKEN + "\";\n}\n",
                StandardCharsets.UTF_8);
        return root;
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

    private static GuardResult runGuard(Path root, Path registry, boolean json) throws Exception {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(guardScript().toString());
        command.add("--root");
        command.add(root.toString());
        command.add("--registry");
        command.add(registry.toString());
        if (json) {
            command.add("--json");
        }

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(false);
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    @Test
    void injectedBlockedTokenMakesGuardExitNonZero(@TempDir Path tempDir) throws Exception {
        Path tree = writeLeakingTree(tempDir.resolve("tree"));
        Path registry = writeRegistry(tempDir, List.of(sha256Hex(FIXTURE_TOKEN)));

        GuardResult result = runGuard(tree, registry, false);

        assertNotEquals(0, result.exitCode, "guard must fail when a blocked token is present");
        assertEquals(1, result.exitCode, "leak must map to exit code 1, not a config error");
        assertTrue(result.stdout.contains("LEAK DETECTED"), "report must announce the leak");
    }

    @Test
    void leakReportNamesOnlyHashPrefixAndFilePath(@TempDir Path tempDir) throws Exception {
        Path tree = writeLeakingTree(tempDir.resolve("tree"));
        String digest = sha256Hex(FIXTURE_TOKEN);
        Path registry = writeRegistry(tempDir, List.of(digest));

        GuardResult result = runGuard(tree, registry, false);

        assertNotEquals(0, result.exitCode);
        assertTrue(result.stdout.contains("hash_prefix=" + digest.substring(0, 12)),
                "report must include the hash prefix");
        assertTrue(result.stdout.contains("Leaking.java"),
                "report must include the leaking file path");
        assertFalse(result.stdout.contains(FIXTURE_TOKEN),
                "report must never print the plaintext blocked token");
        assertFalse(result.stderr.contains(FIXTURE_TOKEN),
                "stderr must never print the plaintext blocked token");
    }

    @Test
    void cleanTreePassesWithZeroExitCode(@TempDir Path tempDir) throws Exception {
        Path tree = writeCleanTree(tempDir.resolve("tree"));
        Path registry = writeRegistry(tempDir, List.of(sha256Hex(FIXTURE_TOKEN)));

        GuardResult result = runGuard(tree, registry, false);

        assertEquals(0, result.exitCode, "clean tree must pass the gate");
        assertTrue(result.stdout.contains("result: CLEAN"), "clean run must report CLEAN");
        assertFalse(result.stdout.contains("LEAK DETECTED"));
    }

    @Test
    void jsonReportExposesOnlyHashPrefixAndPath(@TempDir Path tempDir) throws Exception {
        Path tree = writeLeakingTree(tempDir.resolve("tree"));
        String digest = sha256Hex(FIXTURE_TOKEN);
        Path registry = writeRegistry(tempDir, List.of(digest));

        GuardResult result = runGuard(tree, registry, true);

        assertEquals(1, result.exitCode);
        assertTrue(result.stdout.contains("\"hash_prefix\""));
        assertTrue(result.stdout.contains(digest.substring(0, 12)));
        assertFalse(result.stdout.contains(FIXTURE_TOKEN),
                "JSON report must never contain the plaintext token");
    }

    @Test
    void plaintextRegistryEntryIsRejectedAsConfigError(@TempDir Path tempDir) throws Exception {
        Path tree = writeCleanTree(tempDir.resolve("tree"));
        Path registry = writeRegistry(tempDir, List.of(FIXTURE_TOKEN));

        GuardResult result = runGuard(tree, registry, false);

        assertEquals(2, result.exitCode,
                "a registry containing a non-digest entry must be a config error, not a pass");
        assertTrue(result.stderr.contains("not a SHA-256 hex digest"),
                "config error must explain the rejection");
    }

    @Test
    void missingRegistryIsRejectedAsConfigError(@TempDir Path tempDir) throws Exception {
        Path tree = writeCleanTree(tempDir.resolve("tree"));
        Path registry = tempDir.resolve("does-not-exist.json");

        GuardResult result = runGuard(tree, registry, false);

        assertEquals(2, result.exitCode);
        assertTrue(result.stderr.contains("registry not found"));
    }

    @Test
    void hashComparisonIsDeterministicAcrossRuns(@TempDir Path tempDir) throws Exception {
        Path tree = writeLeakingTree(tempDir.resolve("tree"));
        Path registry = writeRegistry(tempDir, List.of(sha256Hex(FIXTURE_TOKEN)));

        GuardResult first = runGuard(tree, registry, true);
        GuardResult second = runGuard(tree, registry, true);

        assertEquals(first.exitCode, second.exitCode);
        assertEquals(first.stdout, second.stdout,
                "identical inputs must produce byte-identical reports");
    }
}
