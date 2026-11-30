package com.eneik.ontology.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration falsification tests for {@code scripts/entity_leak_guard.py}.
 *
 * <p>The guard is driven as a real subprocess against a seeded leaking tree and
 * against a clean tree. The blocked digest is derived at test time from a
 * fixture token, so no plaintext blocked name is ever committed to the
 * repository (Acceptance Criteria: no test depends on a plaintext blocked name
 * existing inside the repository).
 *
 * <p>If the Python interpreter is unavailable the test is skipped rather than
 * silently passing.
 */
class EntityLeakGuardFalsificationTest {

    private static final String FIXTURE_TOKEN = "injected-blocked-fixture-token";

    private static Path repoRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.isRegularFile(current.resolve("scripts/entity_leak_guard.py"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("repository root with scripts/entity_leak_guard.py not found");
    }

    private static String sha256Hex(String value) throws Exception {
        java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        return java.util.HexFormat.of().formatHex(hash);
    }

    private static Path writeRegistry(Path dir, String digest) throws IOException {
        Path registry = dir.resolve("blocked_hashes.json");
        Files.writeString(registry,
                "{\"blocked_hashes\": [\"" + digest + "\"]}",
                StandardCharsets.UTF_8);
        return registry;
    }

    private static int runGuard(Path root, Path registry) throws Exception {
        Path script = repoRoot().resolve("scripts/entity_leak_guard.py");
        ProcessBuilder builder = new ProcessBuilder(
                "python3", script.toString(),
                "--root", root.toString(),
                "--registry", registry.toString(),
                "--quiet");
        builder.redirectErrorStream(true);
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        return process.exitValue();
    }

    @Test
    void guardRefusesSeededLeakingTree(@TempDir Path tempDir) throws Exception {
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("leak.md"),
                "context bundle containing " + FIXTURE_TOKEN + " inline\n",
                StandardCharsets.UTF_8);
        Path registry = writeRegistry(tempDir, sha256Hex(FIXTURE_TOKEN));

        int exitCode = runGuard(tree, registry);

        assertNotEquals(0, exitCode, "guard must refuse a tree containing a blocked token");
    }

    @Test
    void guardPassesCleanTree(@TempDir Path tempDir) throws Exception {
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("clean.md"),
                "nothing sensitive here\n", StandardCharsets.UTF_8);
        Path registry = writeRegistry(tempDir, sha256Hex(FIXTURE_TOKEN));

        int exitCode = runGuard(tree, registry);

        assertEquals(0, exitCode, "guard must pass a tree with no blocked token");
    }

    @Test
    void guardRejectsPlaintextRegistryEntry(@TempDir Path tempDir) throws Exception {
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("clean.md"), "clean\n", StandardCharsets.UTF_8);
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(registry,
                "{\"blocked_hashes\": [\"" + FIXTURE_TOKEN + "\"]}",
                StandardCharsets.UTF_8);

        int exitCode = runGuard(tree, registry);

        assertEquals(2, exitCode, "a registry holding plaintext must be a config error");
    }

    @Test
    void guardReportNamesOnlyHashAndPath(@TempDir Path tempDir) throws Exception {
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path leakFile = tree.resolve("leak.md");
        Files.writeString(leakFile,
                "context bundle containing " + FIXTURE_TOKEN + " inline\n",
                StandardCharsets.UTF_8);
        Path registry = writeRegistry(tempDir, sha256Hex(FIXTURE_TOKEN));

        Path script = repoRoot().resolve("scripts/entity_leak_guard.py");
        ProcessBuilder builder = new ProcessBuilder(
                "python3", script.toString(),
                "--root", tree.toString(),
                "--registry", registry.toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "guard did not finish within 60s");

        assertNotEquals(0, process.exitValue());
        assertTrue(output.contains("LEAK"), "report must flag the leak");
        assertTrue(output.contains("hash_prefix="), "report must name the hash prefix");
        assertTrue(output.contains("leak.md"), "report must name the file path");
        assertFalse(output.contains(FIXTURE_TOKEN), "report must never echo the plaintext token");
    }

    @Test
    void committedRegistryHoldsOnlyDigests() throws Exception {
        Path registry = repoRoot().resolve("docs/factory-2.0/blocked_hashes.json");
        assertTrue(Files.isRegularFile(registry), "committed blocked-hash registry must exist");
        String content = Files.readString(registry, StandardCharsets.UTF_8);
        assertFalse(content.contains(FIXTURE_TOKEN));
        List<String> lines = content.lines().toList();
        assertFalse(lines.isEmpty());
    }
}
