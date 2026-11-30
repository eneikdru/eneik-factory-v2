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
 * <p>Each test deliberately seeds a leak into a throwaway tree and asserts the
 * guard refuses it. The blocked token is a fixed constant defined here and
 * hashed at runtime into a temporary registry, so no plaintext blocked name is
 * ever committed to the repository.</p>
 */
class EntityLeakGuardFalsificationTest {

    /** Fixed synthetic token used only inside this test; never a real name. */
    private static final String INJECTED_TOKEN = "ZzqFalsificationToken9f3a";

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @Test
    void injectedBlockedTokenProducesNonZeroExitAndHashOnlyReport(@TempDir Path tempDir)
            throws IOException, InterruptedException {
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path leakingFile = tree.resolve("leaking.java");
        Files.writeString(
                leakingFile,
                "class Leaking { String v = \"" + INJECTED_TOKEN + "\"; }\n",
                StandardCharsets.UTF_8);

        Path registry = writeRegistry(tempDir, INJECTED_TOKEN);

        ProcessResult result = runGuard(tempDir, tree, registry, "--json");

        assertEquals(1, result.exitCode, "guard must fail on an injected leak");
        assertTrue(result.stdout.contains("\"leaked\": true"), result.stdout);
        assertTrue(result.stdout.contains("leaking.java"), result.stdout);
        assertTrue(
                result.stdout.contains("hash_prefix"),
                "report must name the hash prefix: " + result.stdout);
        assertFalse(
                result.stdout.contains(INJECTED_TOKEN),
                "report must never echo the plaintext token: " + result.stdout);
    }

    @Test
    void cleanTreePassesWithZeroExit(@TempDir Path tempDir) throws IOException, InterruptedException {
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(
                tree.resolve("clean.java"),
                "class Clean { int x = 1; }\n",
                StandardCharsets.UTF_8);

        Path registry = writeRegistry(tempDir, INJECTED_TOKEN);

        ProcessResult result = runGuard(tempDir, tree, registry, "--json");

        assertEquals(0, result.exitCode, "clean tree must pass: " + result.stdout);
        assertTrue(result.stdout.contains("\"leaked\": false"), result.stdout);
    }

    @Test
    void registryContainingPlaintextIsRejectedAsConfigError(@TempDir Path tempDir)
            throws IOException, InterruptedException {
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("clean.java"), "class Clean {}\n", StandardCharsets.UTF_8);

        Path registry = tempDir.resolve("plaintext_registry.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + INJECTED_TOKEN + "\"]}",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tempDir, tree, registry, "--json");

        assertEquals(2, result.exitCode, "plaintext registry must be a config error");
        assertNotEquals(0, result.exitCode);
    }

    @Test
    void sha256HelperMatchesKnownDigest() throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hashed = digest.digest("abc".getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder();
        for (byte b : hashed) {
            hex.append(String.format("%02x", b));
        }
        assertEquals(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                hex.toString());
    }

    private static Path writeRegistry(Path tempDir, String token) throws IOException {
        String hex = sha256Hex(token);
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + hex + "\"]}",
                StandardCharsets.UTF_8);
        return registry;
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : hashed) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException exc) {
            throw new IllegalStateException(exc);
        }
    }

    private static ProcessResult runGuard(
            Path workingDir, Path tree, Path registry, String... extraArgs)
            throws IOException, InterruptedException {
        Path repoRoot = locateRepoRoot();
        Path script = repoRoot.resolve(GUARD_SCRIPT);
        assertTrue(Files.isRegularFile(script), "guard script not found at " + script);

        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toString());
        command.add("--root");
        command.add(tree.toString());
        command.add("--registry");
        command.add(registry.toString());
        for (String arg : extraArgs) {
            command.add(arg);
        }

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(workingDir.toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "guard process did not finish within 60s");
        return new ProcessResult(process.exitValue(), output);
    }

    private static Path locateRepoRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.isRegularFile(current.resolve(GUARD_SCRIPT))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("could not locate repository root containing " + GUARD_SCRIPT);
    }

    private static final class ProcessResult {
        private final int exitCode;
        private final String stdout;

        private ProcessResult(int exitCode, String stdout) {
            this.exitCode = exitCode;
            this.stdout = stdout;
        }
    }
}
