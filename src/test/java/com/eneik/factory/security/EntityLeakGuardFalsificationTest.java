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
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification suite for the blind SHA-256 leak guard.
 *
 * <p>Each test deliberately constructs the condition the guard exists to
 * catch and asserts that the guard actually fails. A guard that only passes
 * on a clean tree is not a guard; these tests are the severe test (Popper)
 * that the gate is reachable from its own defect.
 *
 * <p>The blocked token is generated inside the test and hashed at runtime.
 * No plaintext blocked name is ever committed to the repository, so the suite
 * itself cannot become the leak it is meant to detect.
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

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

    private Path writeRegistry(Path directory, List<String> digests) throws IOException {
        Path registry = directory.resolve("blocked_hashes.json");
        StringBuilder json = new StringBuilder();
        json.append("{\n  \"blocked_hashes\": [\n");
        for (int i = 0; i < digests.size(); i++) {
            json.append("    \"").append(digests.get(i)).append("\"");
            if (i < digests.size() - 1) {
                json.append(",");
            }
            json.append("\n");
        }
        json.append("  ]\n}\n");
        Files.writeString(registry, json.toString(), StandardCharsets.UTF_8);
        return registry;
    }

    private Path writeFixture(Path directory, String relativePath, String content)
            throws IOException {
        Path file = directory.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }

    private static Path repositoryRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.isRegularFile(current.resolve(GUARD_SCRIPT))) {
                return current;
            }
            current = current.getParent();
        }
        return null;
    }

    private static Path pythonExecutable() {
        for (String candidate : new String[] {"python3", "python"}) {
            try {
                Process probe = new ProcessBuilder(candidate, "--version")
                        .redirectErrorStream(true)
                        .start();
                if (probe.waitFor(10, TimeUnit.SECONDS) && probe.exitValue() == 0) {
                    return Path.of(candidate);
                }
            } catch (IOException | InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        return null;
    }

    private record GuardRun(int exitCode, String stdout, String stderr) {}

    private GuardRun runGuard(Path root, Path registry, boolean asJson) throws Exception {
        Path repoRoot = repositoryRoot();
        Path python = pythonExecutable();
        Assumptions.assumeTrue(repoRoot != null, "guard script not present in tree");
        Assumptions.assumeTrue(python != null, "python interpreter not available");

        List<String> command = new ArrayList<>();
        command.add(python.toString());
        command.add(repoRoot.resolve(GUARD_SCRIPT).toString());
        command.add("--root");
        command.add(root.toString());
        command.add("--registry");
        command.add(registry.toString());
        if (asJson) {
            command.add("--json");
        }

        Process process = new ProcessBuilder(command)
                .directory(repoRoot.toFile())
                .start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(process.waitFor(120, TimeUnit.SECONDS), "guard run timed out");
        return new GuardRun(process.exitValue(), stdout, stderr);
    }

    // ------------------------------------------------------------------
    // Falsification: injected blocked token must be caught
    // ------------------------------------------------------------------

    @Test
    void injectedBlockedTokenProducesNonZeroExitAndHashOnlyReport() throws Exception {
        String blockedToken = "Zq7InjectedBlockedToken" + Long.toHexString(System.nanoTime());
        String digest = sha256Hex(blockedToken);

        Path registryDir = Files.createDirectories(tempDir.resolve("registry"));
        Path registry = writeRegistry(registryDir, List.of(digest));

        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        writeFixture(tree, "src/leaking.py", "value = \"" + blockedToken + "\"\n");

        GuardRun run = runGuard(tree, registry, false);

        assertEquals(1, run.exitCode(),
                "guard must exit non-zero when a blocked token is present");
        assertTrue(run.stdout().contains("LEAK DETECTED"),
                "report must announce the leak: " + run.stdout());
        assertTrue(run.stdout().contains(digest.substring(0, 12)),
                "report must name the hash prefix: " + run.stdout());
        assertTrue(run.stdout().contains("src/leaking.py"),
                "report must name the offending file path: " + run.stdout());
        assertFalse(run.stdout().contains(blockedToken),
                "report must never echo the plaintext blocked name");
    }

    @Test
    void injectedBlockedTokenIsReportedInJsonWithOnlyHashAndPath() throws Exception {
        String blockedToken = "Qm4JsonLeakProbe" + Long.toHexString(System.nanoTime());
        String digest = sha256Hex(blockedToken);

        Path registryDir = Files.createDirectories(tempDir.resolve("registry-json"));
        Path registry = writeRegistry(registryDir, List.of(digest));

        Path tree = Files.createDirectories(tempDir.resolve("tree-json"));
        writeFixture(tree, "docs/notes.md", "prefix " + blockedToken + " suffix\n");

        GuardRun run = runGuard(tree, registry, true);

        assertEquals(1, run.exitCode(), "JSON mode must still gate on exit code");
        assertTrue(run.stdout().contains("\"leaked\": true"), run.stdout());
        assertTrue(run.stdout().contains(digest.substring(0, 12)), run.stdout());
        assertTrue(run.stdout().contains("docs/notes.md"), run.stdout());
        assertFalse(run.stdout().contains(blockedToken),
                "JSON report must never echo the plaintext blocked name");
    }

    @Test
    void cleanTreeWithSameRegistryPasses() throws Exception {
        String blockedToken = "Rt9CleanTreeProbe" + Long.toHexString(System.nanoTime());
        String digest = sha256Hex(blockedToken);

        Path registryDir = Files.createDirectories(tempDir.resolve("registry-clean"));
        Path registry = writeRegistry(registryDir, List.of(digest));

        Path tree = Files.createDirectories(tempDir.resolve("tree-clean"));
        writeFixture(tree, "src/clean.py", "value = \"nothing to see\"\n");

        GuardRun run = runGuard(tree, registry, false);

        assertEquals(0, run.exitCode(),
                "guard must exit zero on a clean tree: " + run.stdout() + run.stderr());
        assertTrue(run.stdout().contains("result: CLEAN"), run.stdout());
    }

    @Test
    void registryContainingPlaintextIsRejectedAsConfigError() throws Exception {
        Path registryDir = Files.createDirectories(tempDir.resolve("registry-bad"));
        Path registry = writeRegistry(registryDir, List.of("not-a-sha256-digest"));

        Path tree = Files.createDirectories(tempDir.resolve("tree-bad"));
        writeFixture(tree, "src/anything.py", "x = 1\n");

        GuardRun run = runGuard(tree, registry, false);

        assertEquals(2, run.exitCode(),
                "a registry that may hold plaintext must be a config error");
        assertTrue(run.stderr().contains("not a SHA-256 hex digest"), run.stderr());
    }

    @Test
    void hashComparisonIsStableAndDistinguishesTokens() {
        String first = sha256Hex("alpha-token");
        String second = sha256Hex("alpha-token");
        String other = sha256Hex("beta-token");

        assertEquals(first, second, "hash comparison must be deterministic");
        assertNotEquals(first, other, "distinct tokens must not collide");
        assertEquals(64, first.length());
    }
}
