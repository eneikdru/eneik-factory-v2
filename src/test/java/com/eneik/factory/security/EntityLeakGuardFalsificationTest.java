package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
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
 * Falsification suite for the blind SHA-256 leak guard.
 *
 * <p>These tests exist to prove the gate <em>fails when it must</em>, not merely
 * that it passes on a clean tree. Each test injects a defect (a blocked token
 * in a seeded tree, a malformed registry, a plaintext registry entry) and
 * asserts the guard reacts with a non-zero result and a report that names only
 * the hash prefix and the file path.</p>
 *
 * <p>Determinism: the blocked token is a fixed literal, hashed with the same
 * SHA-256 construction the guard uses. No randomness, no clock, no generated
 * ids feed any assertion, so every run is reproducible.</p>
 */
class EntityLeakGuardFalsificationTest {

    /**
     * Fixed synthetic token used as the "blocked name" in fixtures. It is a
     * test-only sentinel, not a real blocked name, and it is never committed
     * as a fixture file: it is written into a temporary directory at runtime.
     */
    private static final String BLOCKED_SENTINEL = "Zq7SyntheticBlockedSentinelToken";

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    // ------------------------------------------------------------------
    // Unit-level: hash comparison and registry validation
    // ------------------------------------------------------------------

    @Test
    @DisplayName("sha256 of the sentinel is a 64-char lowercase hex digest")
    void sha256DigestShape() {
        String digest = sha256Hex(BLOCKED_SENTINEL);
        assertEquals(64, digest.length(), "SHA-256 hex digest must be 64 chars");
        assertTrue(digest.matches("[0-9a-f]{64}"), "digest must be lowercase hex");
        assertEquals(digest, digest.toLowerCase(), "digest must be stable");
    }

    @Test
    @DisplayName("hash comparison distinguishes a blocked token from a near-miss")
    void hashComparisonDistinguishesNearMiss() {
        String blocked = sha256Hex(BLOCKED_SENTINEL);
        String nearMiss = sha256Hex(BLOCKED_SENTINEL + "X");
        assertNotEquals(blocked, nearMiss, "a one-char change must change the digest");
        assertFalse(nearMiss.equals(blocked), "near-miss must not match the blocked hash");
    }

    @Test
    @DisplayName("registry loader rejects a plaintext entry (no name may be smuggled in)")
    void registryRejectsPlaintextEntry(@TempDir Path tempDir) throws Exception {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.write(
                registry,
                ("{\"blocked_hashes\": [\"" + BLOCKED_SENTINEL + "\"]}")
                        .getBytes(StandardCharsets.UTF_8));

        GuardRun run = runGuard(tempDir, registry);

        assertEquals(2, run.exitCode, "a plaintext registry entry must be a config error (exit 2)");
        assertTrue(
                run.stderr.contains("not a SHA-256 hex digest"),
                "stderr must explain the registry rejection; was: " + run.stderr);
        assertFalse(
                run.stdout.contains(BLOCKED_SENTINEL),
                "the guard must never echo the plaintext entry");
    }

    @Test
    @DisplayName("registry loader rejects a wrong-length digest")
    void registryRejectsWrongLengthDigest(@TempDir Path tempDir) throws Exception {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.write(
                registry,
                "{\"blocked_hashes\": [\"deadbeef\"]}".getBytes(StandardCharsets.UTF_8));

        GuardRun run = runGuard(tempDir, registry);

        assertEquals(2, run.exitCode, "a short digest must be a config error (exit 2)");
    }

    @Test
    @DisplayName("registry loader rejects a non-hex digest")
    void registryRejectsNonHexDigest(@TempDir Path tempDir) throws Exception {
        Path registry = tempDir.resolve("blocked_hashes.json");
        String nonHex = "z".repeat(64);
        Files.write(
                registry,
                ("{\"blocked_hashes\": [\"" + nonHex + "\"]}")
                        .getBytes(StandardCharsets.UTF_8));

        GuardRun run = runGuard(tempDir, registry);

        assertEquals(2, run.exitCode, "a non-hex digest must be a config error (exit 2)");
    }

    // ------------------------------------------------------------------
    // Integration-level: drive the real script against a seeded tree
    // ------------------------------------------------------------------

    @Test
    @DisplayName("injected blocked token in a seeded tree yields non-zero exit and hash-only report")
    void injectedLeakIsCaught(@TempDir Path tempDir) throws Exception {
        Path registry = writeRegistry(tempDir, sha256Hex(BLOCKED_SENTINEL));
        Path tree = Files.createDirectories(tempDir.resolve("seeded-tree"));
        Path leakingFile = tree.resolve("LeakingSource.java");
        Files.write(
                leakingFile,
                ("class LeakingSource {\n"
                                + "    // injected: "
                                + BLOCKED_SENTINEL
                                + "\n"
                                + "}\n")
                        .getBytes(StandardCharsets.UTF_8));

        GuardRun run = runGuard(tree, registry);

        assertEquals(1, run.exitCode, "an injected leak must fail the gate (exit 1)");
        assertTrue(
                run.stdout.contains("LEAK DETECTED"),
                "report must announce the leak; was: " + run.stdout);
        assertTrue(
                run.stdout.contains("LeakingSource.java"),
                "report must name the leaking file path; was: " + run.stdout);
        assertTrue(
                run.stdout.contains("hash_prefix=" + sha256Hex(BLOCKED_SENTINEL).substring(0, 12)),
                "report must name the hash prefix; was: " + run.stdout);
        assertFalse(
                run.stdout.contains(BLOCKED_SENTINEL),
                "report must never contain the plaintext blocked name; was: " + run.stdout);
        assertFalse(
                run.stderr.contains(BLOCKED_SENTINEL),
                "stderr must never contain the plaintext blocked name; was: " + run.stderr);
    }

    @Test
    @DisplayName("clean tree with a populated registry passes with zero matches")
    void cleanTreePasses(@TempDir Path tempDir) throws Exception {
        Path registry = writeRegistry(tempDir, sha256Hex(BLOCKED_SENTINEL));
        Path tree = Files.createDirectories(tempDir.resolve("clean-tree"));
        Files.write(
                tree.resolve("CleanSource.java"),
                "class CleanSource {\n    int value = 1;\n}\n".getBytes(StandardCharsets.UTF_8));

        GuardRun run = runGuard(tree, registry);

        assertEquals(0, run.exitCode, "a clean tree must pass (exit 0); was: " + run.stdout + run.stderr);
        assertTrue(
                run.stdout.contains("result: CLEAN"),
                "report must state CLEAN; was: " + run.stdout);
        assertTrue(
                run.stdout.contains("0 match") || run.stdout.contains("CLEAN"),
                "report must show zero matches; was: " + run.stdout);
    }

    @Test
    @DisplayName("JSON report of a leak carries only path, line and hash prefix")
    void jsonReportCarriesNoPlaintext(@TempDir Path tempDir) throws Exception {
        Path registry = writeRegistry(tempDir, sha256Hex(BLOCKED_SENTINEL));
        Path tree = Files.createDirectories(tempDir.resolve("json-tree"));
        Files.write(
                tree.resolve("notes.md"),
                ("# notes\n" + BLOCKED_SENTINEL + "\n").getBytes(StandardCharsets.UTF_8));

        GuardRun run = runGuard(tree, registry, "--json");

        assertEquals(1, run.exitCode, "JSON mode must still fail the gate on a leak");
        assertTrue(run.stdout.contains("\"leaked\": true"), "JSON must report leaked=true");
        assertTrue(run.stdout.contains("\"hash_prefix\""), "JSON must carry a hash prefix");
        assertFalse(
                run.stdout.contains(BLOCKED_SENTINEL),
                "JSON report must never contain the plaintext blocked name");
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static Path writeRegistry(Path tempDir, String digest) throws IOException {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.write(
                registry,
                ("{\"blocked_hashes\": [\"" + digest + "\"]}").getBytes(StandardCharsets.UTF_8));
        return registry;
    }

    private static GuardRun runGuard(Path root, Path registry, String... extraArgs) throws Exception {
        Path script = Paths.get(GUARD_SCRIPT).toAbsolutePath().normalize();
        Assumptions.assumeTrue(
                Files.isRegularFile(script),
                "guard script not present at " + script + "; skipping integration assertion");

        List<String> command = new ArrayList<>();
        command.add(pythonExecutable());
        command.add(script.toString());
        command.add("--root");
        command.add(root.toAbsolutePath().toString());
        command.add("--registry");
        command.add(registry.toAbsolutePath().toString());
        for (String arg : extraArgs) {
            command.add(arg);
        }

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(false);
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }

        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new GuardRun(process.exitValue(), stdout, stderr);
    }

    private static String pythonExecutable() {
        String fromEnv = System.getenv("PYTHON");
        return (fromEnv == null || fromEnv.isBlank()) ? "python3" : fromEnv;
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException exc) {
            throw new IllegalStateException("SHA-256 is required by the JVM", exc);
        }
    }

    private static final class GuardRun {
        private final int exitCode;
        private final String stdout;
        private final String stderr;

        private GuardRun(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }
}
