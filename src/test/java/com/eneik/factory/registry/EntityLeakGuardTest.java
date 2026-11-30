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
 * deliberately seed a leaking tree with a token whose SHA-256 digest is placed
 * in a temporary registry, then assert that the guard exits non-zero and that
 * its report names only the hash prefix and the file path. A clean tree must
 * exit zero. The blocked token is generated at test time from a fixed seed
 * string, so no plaintext blocked name is ever committed to the repository.</p>
 */
class EntityLeakGuardTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    /** Fixed seed so the generated token is reproducible across runs. */
    private static final String TOKEN_SEED = "eneik-falsification-fixture-seed";

    private static String generatedBlockedToken() {
        // Deterministic, reproducible token derived from a fixed seed.
        return "blockedtoken" + Integer.toHexString(TOKEN_SEED.hashCode());
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private static Path writeRegistry(Path dir, String digest) throws IOException {
        Path registry = dir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + digest + "\"]}",
                StandardCharsets.UTF_8);
        return registry;
    }

    private static Path writeEmptyRegistry(Path dir) throws IOException {
        Path registry = dir.resolve("blocked_hashes.json");
        Files.writeString(registry, "{\"blocked_hashes\": []}", StandardCharsets.UTF_8);
        return registry;
    }

    private static ProcessResult runGuard(Path root, Path registry) throws Exception {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD_SCRIPT);
        command.add("--root");
        command.add(root.toString());
        command.add("--registry");
        command.add(registry.toString());
        command.add("--json");

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(Path.of("").toAbsolutePath().toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        return new ProcessResult(process.exitValue(), output);
    }

    @Test
    void injectedBlockedTokenIsDetectedAndReportNamesOnlyHashAndPath(@TempDir Path tempDir)
            throws Exception {
        String token = generatedBlockedToken();
        String digest = sha256Hex(token);

        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path leakingFile = tree.resolve("LeakingFixture.java");
        Files.writeString(
                leakingFile,
                "class LeakingFixture {\n    String value = \"" + token + "\";\n}\n",
                StandardCharsets.UTF_8);

        Path registry = writeRegistry(tempDir, digest);
        ProcessResult result = runGuard(tree, registry);

        assertEquals(1, result.exitCode, "guard must exit non-zero on a leak; output=" + result.output);
        assertTrue(result.output.contains("\"leaked\": true"), "report must flag a leak");
        assertTrue(
                result.output.contains(digest.substring(0, 12)),
                "report must name the hash prefix");
        assertTrue(
                result.output.contains("LeakingFixture.java"),
                "report must name the leaking file path");
        assertFalse(
                result.output.contains(token),
                "report must never contain the plaintext blocked token");
    }

    @Test
    void cleanTreePassesWithZeroMatches(@TempDir Path tempDir) throws Exception {
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(
                tree.resolve("CleanFixture.java"),
                "class CleanFixture {\n    int value = 1;\n}\n",
                StandardCharsets.UTF_8);

        Path registry = writeRegistry(tempDir, sha256Hex(generatedBlockedToken()));
        ProcessResult result = runGuard(tree, registry);

        assertEquals(0, result.exitCode, "clean tree must pass; output=" + result.output);
        assertTrue(result.output.contains("\"leaked\": false"));
        assertTrue(result.output.contains("\"matches\": []"));
    }

    @Test
    void emptyRegistryNeverReportsALeak(@TempDir Path tempDir) throws Exception {
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(
                tree.resolve("AnyFixture.java"),
                "class AnyFixture { String s = \"" + generatedBlockedToken() + "\"; }\n",
                StandardCharsets.UTF_8);

        Path registry = writeEmptyRegistry(tempDir);
        ProcessResult result = runGuard(tree, registry);

        assertEquals(0, result.exitCode, "empty registry cannot leak; output=" + result.output);
        assertTrue(result.output.contains("\"registry_size\": 0"));
    }

    @Test
    void plaintextRegistryEntryIsRejectedAsConfigError(@TempDir Path tempDir) throws Exception {
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("AnyFixture.java"), "class AnyFixture {}\n", StandardCharsets.UTF_8);

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + generatedBlockedToken() + "\"]}",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tree, registry);

        assertEquals(2, result.exitCode, "plaintext registry must be a config error; output=" + result.output);
        assertNotEquals(0, result.exitCode);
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
