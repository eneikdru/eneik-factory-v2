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
 * Falsification suite for the blind SHA-256 leak guard.
 *
 * <p>Each test deliberately injects a blocked token into a throw-away fixture
 * tree and asserts that the guard fails (non-zero exit) and that its report
 * names only the hash prefix and the file path. The plaintext token exists
 * only inside the temporary directory created by the test, never inside the
 * repository, so the suite itself cannot trip the guard it verifies.
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    /** A synthetic blocked name used only inside temporary fixtures. */
    private static final String BLOCKED_TOKEN = "Zq7FalsifiedBlockedToken";

    @TempDir
    Path tempDir;

    @Test
    void guardFailsWhenBlockedTokenIsInjected() throws Exception {
        Path registry = writeRegistry(tempDir.resolve("blocked_hashes.json"), BLOCKED_TOKEN);
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path leaking = tree.resolve("leaking.java");
        Files.writeString(
                leaking,
                "class Leaking { String s = \"" + BLOCKED_TOKEN + "\"; }\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(1, result.exitCode, "guard must fail on an injected blocked token");
        assertTrue(result.stdout.contains("LEAK DETECTED"), "report must announce the leak");
        assertTrue(
                result.stdout.contains(leaking.toString()),
                "report must name the leaking file path");
        assertTrue(
                result.stdout.contains(sha256Hex(BLOCKED_TOKEN).substring(0, 12)),
                "report must name the hash prefix");
        assertFalse(
                result.stdout.contains(BLOCKED_TOKEN),
                "report must never print the plaintext blocked name");
    }

    @Test
    void guardPassesOnCleanTree() throws Exception {
        Path registry = writeRegistry(tempDir.resolve("blocked_hashes.json"), BLOCKED_TOKEN);
        Path tree = Files.createDirectories(tempDir.resolve("clean"));
        Files.writeString(
                tree.resolve("clean.java"),
                "class Clean { int value = 42; }\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(0, result.exitCode, "guard must pass on a clean tree");
        assertTrue(result.stdout.contains("result: CLEAN"), "report must state CLEAN");
        assertFalse(result.stdout.contains("LEAK "), "no leak lines expected");
    }

    @Test
    void guardRejectsRegistryContainingPlaintext() throws Exception {
        Path registry = tempDir.resolve("plaintext_registry.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + BLOCKED_TOKEN + "\"]}\n",
                StandardCharsets.UTF_8);
        Path tree = Files.createDirectories(tempDir.resolve("any"));
        Files.writeString(tree.resolve("a.txt"), "hello\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(2, result.exitCode, "a plaintext registry must be a config error");
        assertTrue(
                result.stderr.contains("not a SHA-256 hex digest"),
                "guard must explain why the registry was rejected");
    }

    @Test
    void guardReportsNonZeroForMissingRegistry() throws Exception {
        Path tree = Files.createDirectories(tempDir.resolve("missing"));
        Files.writeString(tree.resolve("a.txt"), "hello\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, tempDir.resolve("does-not-exist.json"));

        assertEquals(2, result.exitCode, "missing registry must be a config error");
    }

    @Test
    void guardDetectsTokenSplitAcrossAdjacentWords() throws Exception {
        Path registry = writeRegistry(tempDir.resolve("blocked_hashes.json"), "alpha beta");
        Path tree = Files.createDirectories(tempDir.resolve("split"));
        Files.writeString(
                tree.resolve("split.md"),
                "the alpha beta sequence appears here\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(1, result.exitCode, "adjacent-token pairs must be hashed too");
        assertFalse(result.stdout.contains("alpha beta"), "plaintext must not be printed");
    }

    @Test
    void guardIgnoresBinaryAndSkippedDirectories() throws Exception {
        Path registry = writeRegistry(tempDir.resolve("blocked_hashes.json"), BLOCKED_TOKEN);
        Path tree = Files.createDirectories(tempDir.resolve("binary"));
        Files.writeString(
                tree.resolve("image.png"),
                BLOCKED_TOKEN,
                StandardCharsets.UTF_8);
        Path skipped = Files.createDirectories(tree.resolve("node_modules"));
        Files.writeString(
                skipped.resolve("dep.js"),
                "const x = \"" + BLOCKED_TOKEN + "\";\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(0, result.exitCode, "binary files and skipped dirs must not be scanned");
    }

    @Test
    void hashComparisonIsStableAndCaseInsensitiveOnRegistryEntries() throws Exception {
        Path registry = tempDir.resolve("upper.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + sha256Hex(BLOCKED_TOKEN).toUpperCase() + "\"]}\n",
                StandardCharsets.UTF_8);
        Path tree = Files.createDirectories(tempDir.resolve("upper"));
        Files.writeString(
                tree.resolve("hit.txt"),
                BLOCKED_TOKEN + "\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(1, result.exitCode, "uppercase registry digests must still match");
        assertNotEquals(0, result.exitCode);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static Path writeRegistry(Path path, String plaintext) throws IOException {
        Files.writeString(
                path,
                "{\"blocked_hashes\": [\"" + sha256Hex(plaintext) + "\"]}\n",
                StandardCharsets.UTF_8);
        return path;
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
        } catch (NoSuchAlgorithmException exc) {
            throw new IllegalStateException("SHA-256 unavailable", exc);
        }
    }

    private static GuardResult runGuard(Path root, Path registry) throws Exception {
        Path script = Path.of(GUARD_SCRIPT).toAbsolutePath().normalize();
        assertTrue(Files.isRegularFile(script), "guard script must exist at " + script);

        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toString());
        command.add("--root");
        command.add(root.toString());
        command.add("--registry");
        command.add(registry.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(false);
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(
                process.waitFor(60, TimeUnit.SECONDS),
                "guard process must terminate within 60s");
        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    private record GuardResult(int exitCode, String stdout, String stderr) {}
}
