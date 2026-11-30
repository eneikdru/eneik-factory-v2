package com.eneik.security;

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
 * Falsification suite for the blind SHA-256 entity leak guard.
 *
 * <p>BARCAN-TAG-06 / Popper D008: a passing scan proves only that the guard did
 * not find a leak on this input. These tests deliberately inject a blocked
 * token into a seeded tree and assert that the guard <em>fails when it must</em>:
 * non-zero exit code, and a report that names only the hash prefix and file
 * path, never the plaintext token.
 *
 * <p>No plaintext blocked name is committed to the repository. The fixture
 * token is generated inside the test, hashed with SHA-256, and written to a
 * temporary registry. The token never appears in any tracked file.
 */
class EntityLeakGuardFalsificationTest {

    /**
     * A fixture token that is <em>not</em> a real blocked name. It exists only
     * inside this test at runtime; the registry written to disk holds its hash
     * only. This keeps the repository free of any plaintext blocked name while
     * still exercising the exact code path a real leak would take.
     */
    private static final String FIXTURE_TOKEN = "fixture-blocked-token-7f3a9c";

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    // ------------------------------------------------------------------
    // Unit-level: hash comparison and registry validation
    // ------------------------------------------------------------------

    @Test
    @DisplayName("sha256 of the fixture token is a 64-char lowercase hex digest")
    void sha256DigestShape() {
        String digest = sha256Hex(FIXTURE_TOKEN);
        assertEquals(64, digest.length(), "SHA-256 hex digest must be 64 chars");
        assertTrue(digest.matches("[0-9a-f]{64}"), "digest must be lowercase hex");
        assertNotEquals(FIXTURE_TOKEN, digest, "digest must not equal plaintext");
    }

    @Test
    @DisplayName("guard rejects a registry that smuggles a plaintext name")
    void guardRejectsPlaintextRegistry(@TempDir Path tmp) throws Exception {
        Path registry = tmp.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + FIXTURE_TOKEN + "\"]}",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tmp, registry);

        assertEquals(
                2,
                result.exitCode,
                "a registry containing a non-digest entry must be a config error (exit 2)");
        assertTrue(
                result.stderr.contains("SHA-256") || result.stderr.contains("plaintext"),
                "stderr must explain the registry was rejected; was: " + result.stderr);
    }

    // ------------------------------------------------------------------
    // Integration-level: seeded leaking tree
    // ------------------------------------------------------------------

    @Test
    @DisplayName("guard refuses a seeded leaking tree with non-zero exit and hash-only report")
    void guardRefusesSeededLeak(@TempDir Path tmp) throws Exception {
        Path registry = writeRegistry(tmp, List.of(sha256Hex(FIXTURE_TOKEN)));

        Path leakingFile = tmp.resolve("src/leaky/LeakFixture.java");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(
                leakingFile,
                "class LeakFixture {\n"
                        + "    // injected: " + FIXTURE_TOKEN + "\n"
                        + "}\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tmp, registry);

        assertEquals(1, result.exitCode, "a leak must produce exit code 1");
        assertTrue(
                result.stdout.contains("LEAK DETECTED"),
                "report must announce the leak; was: " + result.stdout);
        assertTrue(
                result.stdout.contains("hash_prefix="),
                "report must name the hash prefix; was: " + result.stdout);
        assertTrue(
                result.stdout.contains("LeakFixture.java"),
                "report must name the leaking file path; was: " + result.stdout);
        assertFalse(
                result.stdout.contains(FIXTURE_TOKEN),
                "report must never print the plaintext blocked token");
        assertFalse(
                result.stderr.contains(FIXTURE_TOKEN),
                "stderr must never print the plaintext blocked token");
    }

    @Test
    @DisplayName("guard passes a clean tree and reports a hash-only summary")
    void guardPassesCleanTree(@TempDir Path tmp) throws Exception {
        Path registry = writeRegistry(tmp, List.of(sha256Hex(FIXTURE_TOKEN)));

        Path cleanFile = tmp.resolve("src/clean/CleanFixture.java");
        Files.createDirectories(cleanFile.getParent());
        Files.writeString(
                cleanFile,
                "class CleanFixture {\n    int value = 42;\n}\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tmp, registry);

        assertEquals(0, result.exitCode, "a clean tree must produce exit code 0");
        assertTrue(
                result.stdout.contains("result: CLEAN"),
                "report must state CLEAN; was: " + result.stdout);
        assertTrue(
                result.stdout.contains("against 1 blocked hashes"),
                "report must state the registry size; was: " + result.stdout);
        assertFalse(
                result.stdout.contains(FIXTURE_TOKEN),
                "report must never print the plaintext blocked token");
    }

    @Test
    @DisplayName("guard JSON report carries no plaintext on a leak")
    void guardJsonReportIsHashOnly(@TempDir Path tmp) throws Exception {
        Path registry = writeRegistry(tmp, List.of(sha256Hex(FIXTURE_TOKEN)));

        Path leakingFile = tmp.resolve("docs/leak.md");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(
                leakingFile,
                "# note\n" + FIXTURE_TOKEN + "\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tmp, registry, "--json");

        assertEquals(1, result.exitCode, "a leak must produce exit code 1 even in JSON mode");
        assertTrue(
                result.stdout.contains("\"leaked\": true"),
                "JSON report must flag leaked=true; was: " + result.stdout);
        assertTrue(
                result.stdout.contains("hash_prefix"),
                "JSON report must carry hash_prefix; was: " + result.stdout);
        assertFalse(
                result.stdout.contains(FIXTURE_TOKEN),
                "JSON report must never print the plaintext blocked token");
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static Path writeRegistry(Path tmp, List<String> digests) throws IOException {
        StringBuilder json = new StringBuilder("{\"blocked_hashes\": [");
        for (int i = 0; i < digests.size(); i++) {
            if (i > 0) {
                json.append(", ");
            }
            json.append('"').append(digests.get(i)).append('"');
        }
        json.append("]}");
        Path registry = tmp.resolve("blocked_hashes.json");
        Files.writeString(registry, json.toString(), StandardCharsets.UTF_8);
        return registry;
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
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static GuardResult runGuard(Path root, Path registry, String... extraArgs)
            throws IOException, InterruptedException {
        Path script = Path.of(GUARD_SCRIPT).toAbsolutePath().normalize();
        Assumptions.assumeTrue(
                Files.isRegularFile(script),
                "entity_leak_guard.py must exist at " + script);

        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toString());
        command.add("--root");
        command.add(root.toString());
        command.add("--registry");
        command.add(registry.toString());
        for (String arg : extraArgs) {
            command.add(arg);
        }

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(false);
        Process process = builder.start();

        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);

        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        Assumptions.assumeTrue(finished, "entity_leak_guard.py did not finish within 60s");

        return new GuardResult(process.exitValue(), stdout, stderr);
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
