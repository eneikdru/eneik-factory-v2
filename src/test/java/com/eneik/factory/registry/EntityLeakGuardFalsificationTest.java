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
 * <p>The guard is a hard blocking gate, so the tests must prove it fails when
 * it must. Each test seeds a temporary tree with a token whose SHA-256 digest
 * is registered as blocked, then asserts the guard exits non-zero and reports
 * only the hash prefix and file path. No plaintext blocked name is ever
 * committed: the fixture token is generated inside the test and its digest is
 * written to a temporary registry.</p>
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    @Test
    void injectedBlockedTokenMakesGuardExitNonZero() throws Exception {
        String secret = "fixture-blocked-token-" + System.nanoTime();
        String digest = sha256Hex(secret);

        Path registry = writeRegistry(digest);
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(
                tree.resolve("leaking.txt"),
                "harmless line\n" + secret + "\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertNotEquals(0, result.exitCode, "guard must fail on an injected leak");
        assertTrue(result.stdout.contains("LEAK"), "report must name the leak");
        assertTrue(result.stdout.contains(digest.substring(0, 12)), "report must carry the hash prefix");
        assertTrue(result.stdout.contains("leaking.txt"), "report must carry the file path");
        assertFalse(result.stdout.contains(secret), "report must never print the plaintext token");
    }

    @Test
    void cleanTreeMakesGuardExitZero() throws Exception {
        Path registry = writeRegistry(sha256Hex("some-unrelated-token"));
        Path tree = Files.createDirectories(tempDir.resolve("clean"));
        Files.writeString(tree.resolve("clean.txt"), "nothing to see here\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(0, result.exitCode, "guard must pass on a clean tree");
        assertTrue(result.stdout.contains("CLEAN"), "report must state CLEAN");
    }

    @Test
    void registryRejectsPlaintextEntry() throws Exception {
        Path registry = tempDir.resolve("bad-registry.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"not-a-digest\"]}",
                StandardCharsets.UTF_8);
        Path tree = Files.createDirectories(tempDir.resolve("tree2"));
        Files.writeString(tree.resolve("a.txt"), "x\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, registry);

        assertEquals(2, result.exitCode, "malformed registry must be a config error");
    }

    private Path writeRegistry(String digest) throws IOException {
        Path registry = tempDir.resolve("registry.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + digest + "\"]}",
                StandardCharsets.UTF_8);
        return registry;
    }

    private GuardResult runGuard(Path tree, Path registry) throws Exception {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD_SCRIPT);
        command.add("--root");
        command.add(tree.toString());
        command.add("--registry");
        command.add(registry.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("guard did not finish within 60s");
        }
        return new GuardResult(process.exitValue(), output);
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            builder.append(String.format("%02x", b));
        }
        return builder.toString();
    }

    private static final class GuardResult {
        private final int exitCode;
        private final String stdout;

        private GuardResult(int exitCode, String stdout) {
            this.exitCode = exitCode;
            this.stdout = stdout;
        }
    }
}
