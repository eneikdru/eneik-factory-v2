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
 * <p>Popper D008: a guard that only ever runs on a clean tree proves nothing.
 * Each test here injects a blocked token into a fixture and asserts the gate
 * actually refuses. The blocked token is generated at test time and only its
 * SHA-256 digest is written to the temporary registry, so no plaintext blocked
 * name is committed to the repository.</p>
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    @Test
    void injectedBlockedTokenMakesTheGuardExitNonZeroAndReportOnlyHashAndPath()
            throws IOException, InterruptedException {
        String blockedToken = "blocked-token-" + System.nanoTime();
        String digest = sha256Hex(blockedToken);

        Path registry = writeRegistry(digest);
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path leakingFile = tree.resolve("leaking.java");
        Files.writeString(
                leakingFile,
                "class Leaking { String s = \"" + blockedToken + "\"; }\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tree, registry);

        assertEquals(1, result.exitCode, "guard must refuse a leaking tree");
        assertTrue(
                result.stdout.contains("LEAK"),
                "report must name the leak: " + result.stdout);
        assertTrue(
                result.stdout.contains(digest.substring(0, 12)),
                "report must carry the hash prefix: " + result.stdout);
        assertTrue(
                result.stdout.contains("leaking.java"),
                "report must carry the file path: " + result.stdout);
        assertFalse(
                result.stdout.contains(blockedToken),
                "report must never print the plaintext blocked token");
    }

    @Test
    void cleanTreePassesWithZeroMatches() throws IOException, InterruptedException {
        String digest = sha256Hex("a-token-that-is-not-present-" + System.nanoTime());
        Path registry = writeRegistry(digest);
        Path tree = Files.createDirectories(tempDir.resolve("clean"));
        Files.writeString(
                tree.resolve("clean.java"),
                "class Clean { int x = 1; }\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tree, registry);

        assertEquals(0, result.exitCode, "clean tree must pass: " + result.stderr);
        assertTrue(result.stdout.contains("result: CLEAN"), result.stdout);
        assertTrue(result.stdout.contains("0 match") || result.stdout.contains("CLEAN"), result.stdout);
    }

    @Test
    void plaintextRegistryEntryIsRejectedWithUsageError() throws IOException, InterruptedException {
        Path registry = tempDir.resolve("plaintext-registry.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"not-a-sha256-digest\"]}\n",
                StandardCharsets.UTF_8);
        Path tree = Files.createDirectories(tempDir.resolve("plain"));
        Files.writeString(tree.resolve("a.txt"), "hello\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tree, registry);

        assertEquals(2, result.exitCode, "malformed registry must be a config error");
        assertTrue(
                result.stderr.contains("SHA-256") || result.stderr.contains("registry"),
                result.stderr);
    }

    @Test
    void missingRegistryIsAConfigErrorNotASilentPass() throws IOException, InterruptedException {
        Path tree = Files.createDirectories(tempDir.resolve("noreg"));
        Files.writeString(tree.resolve("a.txt"), "hello\n", StandardCharsets.UTF_8);
        Path missing = tempDir.resolve("does-not-exist.json");

        ProcessResult result = runGuard(tree, missing);

        assertEquals(2, result.exitCode, "missing registry must not pass silently");
        assertNotEquals(0, result.exitCode);
    }

    @Test
    void committedRegistryContainsOnlySha256Digests() throws IOException {
        Path committed = Path.of("docs", "factory-2.0", "blocked_hashes.json");
        assertTrue(Files.isRegularFile(committed), "committed registry must exist");
        String body = Files.readString(committed, StandardCharsets.UTF_8);
        // Every quoted 64-char hex run is a digest; no other quoted value may
        // look like a name. The _comment key is allowed.
        java.util.regex.Matcher matcher =
                java.util.regex.Pattern.compile("\"([^\"]*)\"").matcher(body);
        List<String> values = new ArrayList<>();
        while (matcher.find()) {
            values.add(matcher.group(1));
        }
        for (String value : values) {
            if (value.startsWith("Blind leak guard registry")) {
                continue;
            }
            if (value.equals("blocked_hashes") || value.equals("_comment")) {
                continue;
            }
            assertTrue(
                    value.matches("[0-9a-f]{64}"),
                    "registry value is not a SHA-256 digest: " + value);
        }
    }

    private Path writeRegistry(String digest) throws IOException {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + digest + "\"]}\n",
                StandardCharsets.UTF_8);
        return registry;
    }

    private ProcessResult runGuard(Path root, Path registry)
            throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add(pythonExecutable());
        command.add(GUARD_SCRIPT);
        command.add("--root");
        command.add(root.toString());
        command.add("--registry");
        command.add(registry.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(Path.of("").toAbsolutePath().toFile());
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new AssertionError("entity_leak_guard.py did not finish within 60s");
        }
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    private static String pythonExecutable() {
        String fromEnv = System.getenv("PYTHON");
        return fromEnv == null || fromEnv.isBlank() ? "python3" : fromEnv;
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

    private static final class ProcessResult {
        final int exitCode;
        final String stdout;
        final String stderr;

        ProcessResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }
}
