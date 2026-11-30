package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for {@code scripts/entity_leak_guard.py}.
 *
 * <p>The guard is only useful if it fails when it must. These tests seed a
 * temporary tree with a token whose SHA-256 digest is registered as blocked,
 * run the real script as a subprocess, and assert that it exits non-zero and
 * reports only the hash prefix and file path. The blocked token is generated
 * at test time from a fixed seed, so no plaintext blocked name is ever
 * committed to the repository.</p>
 */
class EntityLeakGuardTest {

    /** Fixed seed: the fixture token is reproducible but never committed. */
    private static final String FIXTURE_SEED = "eneik-leak-guard-falsification-fixture";

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @Test
    @DisplayName("guard exits non-zero and reports only hash prefix and path on an injected leak")
    void guardDetectsInjectedLeak(@TempDir Path tempDir) throws Exception {
        String blockedToken = fixtureToken();
        String digest = sha256Hex(blockedToken);

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + digest + "\"]}\n",
                StandardCharsets.UTF_8);

        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path leakingFile = tree.resolve("LeakingFixture.java");
        Files.writeString(
                leakingFile,
                "class LeakingFixture {\n    String value = \"" + blockedToken + "\";\n}\n",
                StandardCharsets.UTF_8);

        GuardRun run = runGuard(tree, registry);

        assertEquals(1, run.exitCode, "guard must refuse a leaking tree; output was:\n" + run.output);
        assertTrue(run.output.contains("LEAK"), "report must flag a leak; output was:\n" + run.output);
        assertTrue(
                run.output.contains(digest.substring(0, 12)),
                "report must name the hash prefix; output was:\n" + run.output);
        assertTrue(
                run.output.contains("LeakingFixture.java"),
                "report must name the file path; output was:\n" + run.output);
        assertFalse(
                run.output.contains(blockedToken),
                "report must never print the plaintext blocked name; output was:\n" + run.output);
    }

    @Test
    @DisplayName("guard exits zero on a clean tree")
    void guardPassesCleanTree(@TempDir Path tempDir) throws Exception {
        String digest = sha256Hex(fixtureToken());

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + digest + "\"]}\n",
                StandardCharsets.UTF_8);

        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(
                tree.resolve("CleanFixture.java"),
                "class CleanFixture {\n    int value = 42;\n}\n",
                StandardCharsets.UTF_8);

        GuardRun run = runGuard(tree, registry);

        assertEquals(0, run.exitCode, "clean tree must pass; output was:\n" + run.output);
        assertTrue(run.output.contains("CLEAN"), "report must state CLEAN; output was:\n" + run.output);
    }

    @Test
    @DisplayName("guard rejects a registry containing a plaintext entry")
    void guardRejectsPlaintextRegistry(@TempDir Path tempDir) throws Exception {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + fixtureToken() + "\"]}\n",
                StandardCharsets.UTF_8);

        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("CleanFixture.java"), "class CleanFixture {}\n", StandardCharsets.UTF_8);

        GuardRun run = runGuard(tree, registry);

        assertEquals(2, run.exitCode, "a plaintext registry must be a config error; output was:\n" + run.output);
        assertFalse(
                run.output.contains(fixtureToken()),
                "the guard must not echo the plaintext entry; output was:\n" + run.output);
    }

    @Test
    @DisplayName("committed blocked-hash registry contains only 64-char hex digests")
    void committedRegistryIsHashOnly() throws Exception {
        Path registry = Path.of("docs", "factory-2.0", "blocked_hashes.json");
        assertTrue(Files.isRegularFile(registry), "committed registry must exist at " + registry);
        String content = Files.readString(registry, StandardCharsets.UTF_8);
        for (String line : content.split("\n")) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("\"") || trimmed.startsWith("\"_")) {
                continue;
            }
            String candidate = trimmed.replaceAll("[\",]", "").trim();
            if (candidate.isEmpty()) {
                continue;
            }
            assertTrue(
                    candidate.matches("[0-9a-f]{64}"),
                    "registry entry is not a SHA-256 hex digest: " + candidate);
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static String fixtureToken() {
        return "blocked-" + sha256Hex(FIXTURE_SEED).substring(0, 16);
    }

    private static String sha256Hex(String value) {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                builder.append(String.format("%02x", b));
            }
            return builder.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static GuardRun runGuard(Path root, Path registry) throws IOException, InterruptedException {
        Path script = Path.of(GUARD_SCRIPT);
        assertTrue(Files.isRegularFile(script), "guard script must exist at " + script);

        List<String> command = new ArrayList<>();
        command.add(pythonExecutable());
        command.add(script.toAbsolutePath().toString());
        command.add("--root");
        command.add(root.toAbsolutePath().toString());
        command.add("--registry");
        command.add(registry.toAbsolutePath().toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();

        String output;
        try (InputStream stream = process.getInputStream()) {
            output = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "guard subprocess did not finish within 60s");
        assertNotEquals(-1, process.exitValue(), "guard subprocess produced no exit code");
        return new GuardRun(process.exitValue(), output);
    }

    private static String pythonExecutable() {
        String configured = System.getenv("PYTHON");
        return configured == null || configured.isBlank() ? "python3" : configured;
    }

    private static final class GuardRun {
        private final int exitCode;
        private final String output;

        private GuardRun(int exitCode, String output) {
            this.exitCode = exitCode;
            this.output = output;
        }
    }
}
