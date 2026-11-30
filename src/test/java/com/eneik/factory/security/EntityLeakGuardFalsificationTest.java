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
 * Falsification tests for the blind SHA-256 entity leak guard.
 *
 * <p>Popper D008: a gate is only proven when it is shown to FAIL on input that
 * must fail. Every test here injects a blocked token into a throwaway fixture
 * tree and asserts the guard returns a non-zero exit code and a report that
 * names only the hash prefix and file path. The plaintext token is generated
 * inside the test and never committed to the repository, satisfying the
 * acceptance criterion that no test depends on a plaintext blocked name
 * existing inside the repository.
 */
class EntityLeakGuardFalsificationTest {

    private static final Path GUARD = Path.of("scripts", "entity_leak_guard.py");

    @TempDir
    Path tempDir;

    @Test
    void guardScriptExistsAndIsRunnable() {
        assertTrue(Files.isRegularFile(GUARD), "scripts/entity_leak_guard.py must exist");
    }

    @Test
    void injectedBlockedTokenIsDetectedWithNonZeroExit() throws Exception {
        String blockedToken = "InjectedBlockedToken" + System.nanoTime();
        String digest = sha256Hex(blockedToken);

        Path registry = writeRegistry(digest);
        Path leakingFile = tempDir.resolve("leaking.java");
        Files.writeString(
                leakingFile,
                "class Leaking { String s = \"" + blockedToken + "\"; }\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, registry);

        assertEquals(1, result.exitCode, "guard must exit non-zero on a leak");
        assertTrue(result.stdout.contains("LEAK"), "report must flag a leak");
        assertTrue(result.stdout.contains("leaking.java"), "report must name the file path");
        assertFalse(result.stdout.contains(blockedToken), "report must never print the plaintext token");
        assertTrue(
                result.stdout.contains(digest.substring(0, 12)),
                "report must include the hash prefix");
    }

    @Test
    void cleanTreePassesWithZeroExit() throws Exception {
        String blockedToken = "InjectedBlockedToken" + System.nanoTime();
        String digest = sha256Hex(blockedToken);

        Path registry = writeRegistry(digest);
        Path cleanFile = tempDir.resolve("clean.java");
        Files.writeString(cleanFile, "class Clean { int x = 1; }\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, registry);

        assertEquals(0, result.exitCode, "guard must exit zero on a clean tree");
        assertTrue(result.stdout.contains("CLEAN"), "report must state CLEAN");
        assertFalse(result.stdout.contains("LEAK"), "report must not flag a leak");
    }

    @Test
    void malformedRegistryIsRejectedWithConfigErrorExit() throws Exception {
        Path registry = tempDir.resolve("bad_registry.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"not-a-sha256-digest\"]}\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, registry);

        assertEquals(2, result.exitCode, "malformed registry must yield usage/config exit code 2");
        assertTrue(
                result.stderr.contains("blocked-hash"),
                "stderr must explain the registry rejection");
    }

    @Test
    void missingRegistryIsRejectedWithConfigErrorExit() throws Exception {
        Path missing = tempDir.resolve("does-not-exist.json");

        GuardResult result = runGuard(tempDir, missing);

        assertEquals(2, result.exitCode, "missing registry must yield usage/config exit code 2");
    }

    @Test
    void jsonReportContainsOnlyHashPrefixAndPath() throws Exception {
        String blockedToken = "InjectedBlockedToken" + System.nanoTime();
        String digest = sha256Hex(blockedToken);

        Path registry = writeRegistry(digest);
        Path leakingFile = tempDir.resolve("leaking.md");
        Files.writeString(leakingFile, "prefix " + blockedToken + " suffix\n", StandardCharsets.UTF_8);

        GuardResult result = runGuardJson(tempDir, registry);

        assertEquals(1, result.exitCode, "guard must exit non-zero on a leak");
        assertTrue(result.stdout.contains("\"leaked\": true"), "JSON report must mark leaked=true");
        assertTrue(result.stdout.contains("hash_prefix"), "JSON report must carry hash_prefix");
        assertFalse(result.stdout.contains(blockedToken), "JSON report must never print the plaintext token");
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private Path writeRegistry(String digest) throws IOException {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + digest + "\"]}\n",
                StandardCharsets.UTF_8);
        return registry;
    }

    private GuardResult runGuard(Path root, Path registry) throws Exception {
        return run(List.of("python3", GUARD.toString(), "--root", root.toString(), "--registry", registry.toString()));
    }

    private GuardResult runGuardJson(Path root, Path registry) throws Exception {
        return run(List.of(
                "python3",
                GUARD.toString(),
                "--root",
                root.toString(),
                "--registry",
                registry.toString(),
                "--json"));
    }

    private GuardResult run(List<String> command) throws Exception {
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

    private record GuardResult(int exitCode, String stdout, String stderr) {}
}
