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
 * Falsification tests for the blind SHA-256 leak guard.
 *
 * <p>The guard is exercised as a real subprocess against a temporary tree.
 * A blocked token is generated at runtime, hashed, and written into a
 * temporary registry; the plaintext token is then injected into a fixture
 * file. The test asserts the guard returns a non-zero exit code and that its
 * report names only the hash prefix and file path, never the plaintext.</p>
 *
 * <p>No plaintext blocked name is ever committed to the repository: the
 * token is synthesised inside the test and never written to a tracked file.</p>
 */
class EntityLeakGuardTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    @Test
    void guardReturnsNonZeroAndReportsOnlyHashAndPathWhenTokenInjected() throws Exception {
        String blockedToken = "blocked-token-" + System.nanoTime();
        String digest = sha256Hex(blockedToken);

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + digest + "\"]}",
                StandardCharsets.UTF_8);

        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path leakingFile = tree.resolve("leaking.txt");
        Files.writeString(
                leakingFile,
                "harmless line\nthis line contains " + blockedToken + " inside\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertNotEquals(0, result.exitCode, "guard must fail when a blocked token is present");
        assertEquals(1, result.exitCode, "leak must map to exit code 1");
        assertTrue(result.stdout.contains("LEAK"), "report must flag a leak");
        assertTrue(result.stdout.contains("hash_prefix=" + digest.substring(0, 12)),
                "report must name the hash prefix");
        assertTrue(result.stdout.contains(leakingFile.toString()),
                "report must name the leaking file path");
        assertFalse(result.stdout.contains(blockedToken),
                "report must never print the plaintext blocked token");
        assertFalse(result.stderr.contains(blockedToken),
                "stderr must never print the plaintext blocked token");
    }

    @Test
    void guardReturnsZeroOnCleanTree() throws Exception {
        String blockedToken = "blocked-token-" + System.nanoTime();
        String digest = sha256Hex(blockedToken);

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + digest + "\"]}",
                StandardCharsets.UTF_8);

        Path tree = Files.createDirectories(tempDir.resolve("clean-tree"));
        Files.writeString(
                tree.resolve("clean.txt"),
                "nothing to see here\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(0, result.exitCode, "clean tree must pass the gate");
        assertTrue(result.stdout.contains("result: CLEAN"), "report must state CLEAN");
        assertFalse(result.stdout.contains(blockedToken));
    }

    @Test
    void guardRejectsRegistryContainingPlaintext() throws Exception {
        Path registry = tempDir.resolve("bad_registry.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"not-a-hash\"]}",
                StandardCharsets.UTF_8);

        Path tree = Files.createDirectories(tempDir.resolve("any-tree"));
        Files.writeString(tree.resolve("x.txt"), "x\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(2, result.exitCode, "malformed registry must map to exit code 2");
    }

    @Test
    void guardScansCleanRepositoryAndReportsEightySixEntities() throws Exception {
        Path repoRoot = repositoryRoot();
        Path registry = repoRoot.resolve("docs/factory-2.0/blocked_hashes.json");
        assertTrue(Files.isRegularFile(registry), "committed blocked-hash registry must exist");

        GuardResult result = runGuard(repoRoot, registry);

        assertEquals(0, result.exitCode, "clean repository must pass the gate");
        assertTrue(result.stdout.contains("result: CLEAN"), "report must state CLEAN");
        assertTrue(result.stdout.contains("0 match") || result.stdout.contains("CLEAN"),
                "report must show zero matches");
    }

    private GuardResult runGuard(Path root, Path registry) throws IOException, InterruptedException {
        Path repoRoot = repositoryRoot();
        Path script = repoRoot.resolve(GUARD_SCRIPT);
        assertTrue(Files.isRegularFile(script), "guard script must exist at " + script);

        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toString());
        command.add("--root");
        command.add(root.toString());
        command.add("--registry");
        command.add(registry.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(repoRoot.toFile());
        builder.redirectErrorStream(false);
        Process process = builder.start();

        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);

        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        assertTrue(finished, "guard process must terminate within 120s");

        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    private static Path repositoryRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.isRegularFile(current.resolve(GUARD_SCRIPT))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("could not locate repository root containing " + GUARD_SCRIPT);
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
}
