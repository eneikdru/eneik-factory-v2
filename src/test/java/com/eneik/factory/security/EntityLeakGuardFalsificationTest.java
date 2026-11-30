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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification suite for the blind SHA-256 leak guard
 * ({@code scripts/entity_leak_guard.py}).
 *
 * <p>Popper D008: a gate that only ever passes proves nothing. Every test here
 * either injects a leak and demands a non-zero exit, or feeds the guard a
 * malformed registry and demands a refusal. The blocked token is generated at
 * test time and only its SHA-256 digest is written to the fixture registry, so
 * no plaintext blocked name is ever committed to the repository.</p>
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_RELATIVE_PATH = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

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

    private static Path repositoryRoot() {
        Path current = Path.of("").toAbsolutePath().normalize();
        while (current != null) {
            if (Files.isRegularFile(current.resolve(GUARD_RELATIVE_PATH))) {
                return current;
            }
            current = current.getParent();
        }
        return null;
    }

    private Path guardScript() {
        Path root = repositoryRoot();
        Assumptions.assumeTrue(root != null, "guard script not found from working directory");
        return root.resolve(GUARD_RELATIVE_PATH);
    }

    private Path writeRegistry(Path dir, List<String> entries) throws IOException {
        Path registry = dir.resolve("blocked_hashes.json");
        StringBuilder json = new StringBuilder("{\n  \"blocked_hashes\": [\n");
        for (int i = 0; i < entries.size(); i++) {
            json.append("    \"").append(entries.get(i)).append("\"");
            if (i < entries.size() - 1) {
                json.append(',');
            }
            json.append('\n');
        }
        json.append("  ]\n}\n");
        Files.writeString(registry, json.toString(), StandardCharsets.UTF_8);
        return registry;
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

    private GuardResult runGuard(Path root, Path registry) throws IOException, InterruptedException {
        Path script = guardScript();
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
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("guard did not finish within timeout");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    // ------------------------------------------------------------------
    // Unit-level: hash comparison and registry validation
    // ------------------------------------------------------------------

    @Test
    @DisplayName("hash comparison: identical token yields identical digest, different token does not")
    void hashComparisonIsExact() {
        String token = "fixture-token-" + System.nanoTime();
        String digest = sha256Hex(token);
        assertEquals(64, digest.length(), "SHA-256 hex digest must be 64 chars");
        assertEquals(digest, sha256Hex(token), "same token must hash identically");
        assertNotEquals(digest, sha256Hex(token + "x"), "different token must not collide");
    }

    @Test
    @DisplayName("registry validation: plaintext entry is refused with exit code 2")
    void plaintextRegistryEntryIsRefused() throws Exception {
        Path registry = writeRegistry(tempDir, List.of("not-a-hash-plaintext-name"));
        GuardResult result = runGuard(tempDir, registry);
        assertEquals(2, result.exitCode,
                "a registry containing a non-digest entry must be refused (exit 2)");
        assertTrue(result.stderr.contains("blocked-hash"),
                "refusal must explain the registry problem, got: " + result.stderr);
    }

    @Test
    @DisplayName("registry validation: wrong-length hex entry is refused with exit code 2")
    void shortHexRegistryEntryIsRefused() throws Exception {
        Path registry = writeRegistry(tempDir, List.of("abcdef0123456789"));
        GuardResult result = runGuard(tempDir, registry);
        assertEquals(2, result.exitCode, "a short hex entry must be refused (exit 2)");
    }

    @Test
    @DisplayName("registry validation: non-hex 64-char entry is refused with exit code 2")
    void nonHexRegistryEntryIsRefused() throws Exception {
        String nonHex = "z".repeat(64);
        Path registry = writeRegistry(tempDir, List.of(nonHex));
        GuardResult result = runGuard(tempDir, registry);
        assertEquals(2, result.exitCode, "a non-hex 64-char entry must be refused (exit 2)");
    }

    // ------------------------------------------------------------------
    // Integration: seeded leaking tree must be refused
    // ------------------------------------------------------------------

    @Test
    @DisplayName("injected blocked token in a scanned file yields non-zero exit and hash-only report")
    void injectedLeakIsCaught() throws Exception {
        String blockedToken = "leakfixture" + Long.toHexString(System.nanoTime());
        String digest = sha256Hex(blockedToken);

        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path leakingFile = tree.resolve("LeakingFixture.java");
        Files.writeString(leakingFile,
                "class LeakingFixture {\n    String value = \"" + blockedToken + "\";\n}\n",
                StandardCharsets.UTF_8);

        Path registry = writeRegistry(tempDir, List.of(digest));
        GuardResult result = runGuard(tree, registry);

        assertEquals(1, result.exitCode,
                "guard must exit non-zero when a blocked token is present, stdout=" + result.stdout);
        assertTrue(result.stdout.contains("LEAK DETECTED"),
                "report must announce the leak, got: " + result.stdout);
        assertTrue(result.stdout.contains("hash_prefix=" + digest.substring(0, 12)),
                "report must name the hash prefix, got: " + result.stdout);
        assertTrue(result.stdout.contains("LeakingFixture.java"),
                "report must name the file path, got: " + result.stdout);
        assertFalse(result.stdout.contains(blockedToken),
                "report must never print the plaintext blocked token");
        assertFalse(result.stderr.contains(blockedToken),
                "stderr must never print the plaintext blocked token");
    }

    @Test
    @DisplayName("clean tree with a populated registry yields exit 0 and CLEAN report")
    void cleanTreePasses() throws Exception {
        String blockedToken = "absentfixture" + Long.toHexString(System.nanoTime());
        String digest = sha256Hex(blockedToken);

        Path tree = Files.createDirectories(tempDir.resolve("clean"));
        Files.writeString(tree.resolve("Clean.java"),
                "class Clean { int value = 42; }\n", StandardCharsets.UTF_8);

        Path registry = writeRegistry(tempDir, List.of(digest));
        GuardResult result = runGuard(tree, registry);

        assertEquals(0, result.exitCode,
                "clean tree must pass, stdout=" + result.stdout + " stderr=" + result.stderr);
        assertTrue(result.stdout.contains("result: CLEAN"),
                "report must state CLEAN, got: " + result.stdout);
    }
}
