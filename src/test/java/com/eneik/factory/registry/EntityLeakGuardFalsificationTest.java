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
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the blind SHA-256 leak guard.
 *
 * <p>The guard is only trustworthy if it fails when it must. These tests
 * inject a synthetic blocked token into a fixture tree, derive its SHA-256
 * digest at runtime, and assert that the guard reports a leak with a non-zero
 * exit code. No plaintext blocked name is committed: the fixture token is
 * generated inside the test and only its digest reaches the registry.</p>
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    @Test
    void guardReportsLeakWhenBlockedTokenIsInjected() throws Exception {
        String blockedToken = "synthetic-blocked-token-" + System.nanoTime();
        String digest = sha256Hex(blockedToken);

        Path registry = writeRegistry(digest);
        Path leakingFile = tempDir.resolve("leaking.txt");
        Files.writeString(
                leakingFile,
                "clean line\nthis line contains " + blockedToken + " inline\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, registry);

        assertEquals(1, result.exitCode, "guard must exit non-zero on a leak");
        assertTrue(result.stdout.contains("LEAK"), "report must name the leak");
        assertTrue(
                result.stdout.contains(digest.substring(0, 12)),
                "report must include the hash prefix");
        assertTrue(
                result.stdout.contains(leakingFile.toString()),
                "report must include the file path");
        assertFalse(
                result.stdout.contains(blockedToken),
                "report must never print the plaintext blocked token");
    }

    @Test
    void guardExitsZeroOnCleanTree() throws Exception {
        String blockedToken = "synthetic-blocked-token-" + System.nanoTime();
        String digest = sha256Hex(blockedToken);

        Path registry = writeRegistry(digest);
        Files.writeString(
                tempDir.resolve("clean.txt"),
                "nothing to see here\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, registry);

        assertEquals(0, result.exitCode, "guard must exit zero on a clean tree");
        assertTrue(result.stdout.contains("CLEAN"), "report must state CLEAN");
    }

    @Test
    void guardRejectsRegistryContainingPlaintext() throws Exception {
        Path registry = tempDir.resolve("bad-registry.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"not-a-hash\"]}",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, registry);

        assertEquals(2, result.exitCode, "malformed registry must be a config error");
    }

    @Test
    void guardRejectsMissingRegistry() throws Exception {
        Path missing = tempDir.resolve("does-not-exist.json");

        GuardResult result = runGuard(tempDir, missing);

        assertEquals(2, result.exitCode, "missing registry must be a config error");
    }

    @Test
    void guardMatchesMultiTokenBlockedNames() throws Exception {
        String blockedToken = "multi token blocked name " + System.nanoTime();
        String digest = sha256Hex(blockedToken);

        Path registry = writeRegistry(digest);
        Files.writeString(
                tempDir.resolve("multi.txt"),
                "prefix " + blockedToken + " suffix\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, registry);

        assertEquals(1, result.exitCode, "multi-token blocked names must be caught");
        assertTrue(result.stdout.contains(digest.substring(0, 12)));
    }

    @Test
    void sha256HelperIsDeterministic() {
        assertEquals(sha256Hex("abc"), sha256Hex("abc"));
        assertNotEquals(sha256Hex("abc"), sha256Hex("abd"));
        assertEquals(64, sha256Hex("abc").length());
    }

    private Path writeRegistry(String digest) throws IOException {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + digest + "\"]}",
                StandardCharsets.UTF_8);
        return registry;
    }

    private GuardResult runGuard(Path root, Path registry) throws Exception {
        Path script = Path.of(GUARD_SCRIPT).toAbsolutePath();
        assertTrue(Files.isRegularFile(script), "guard script must exist: " + script);

        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                script.toString(),
                "--root", root.toString(),
                "--registry", registry.toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "guard process must terminate");
        return new GuardResult(process.exitValue(), output);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private record GuardResult(int exitCode, String stdout) {
    }
}
