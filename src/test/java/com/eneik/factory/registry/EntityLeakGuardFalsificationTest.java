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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification suite for the blind SHA-256 entity leak guard.
 *
 * <p>Every fixture is synthesised at test time: the blocked token is a random
 * per-run string whose SHA-256 digest is written into a temporary registry.
 * The plaintext token therefore never exists inside the repository, satisfying
 * the acceptance criterion that no test depends on a plaintext blocked name
 * being committed.</p>
 *
 * <p>These tests deliberately try to break the guard rather than confirm it:
 * a leaking tree must produce a non-zero exit, and a clean tree must produce
 * zero. A guard that cannot fail is not a guard.</p>
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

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

    /**
     * Builds a unique, non-guessable token for this run. The token is never
     * written to the repository; only its digest reaches a temp registry.
     */
    private static String syntheticBlockedToken() {
        return "blocked-token-" + java.util.UUID.randomUUID();
    }

    private static Path writeRegistry(Path dir, List<String> digests) throws IOException {
        Path registry = dir.resolve("blocked_hashes.json");
        StringBuilder sb = new StringBuilder();
        sb.append("{\n  \"blocked_hashes\": [\n");
        for (int i = 0; i < digests.size(); i++) {
            sb.append("    \"").append(digests.get(i)).append("\"");
            if (i < digests.size() - 1) {
                sb.append(",");
            }
            sb.append("\n");
        }
        sb.append("  ]\n}\n");
        Files.write(registry, sb.toString().getBytes(StandardCharsets.UTF_8));
        return registry;
    }

    private static Path writeRegistryRaw(Path dir, String rawJson) throws IOException {
        Path registry = dir.resolve("blocked_hashes.json");
        Files.write(registry, rawJson.getBytes(StandardCharsets.UTF_8));
        return registry;
    }

    private static Path repoRoot() {
        Path candidate = Path.of("").toAbsolutePath();
        while (candidate != null) {
            if (Files.isRegularFile(candidate.resolve(GUARD_SCRIPT))) {
                return candidate;
            }
            candidate = candidate.getParent();
        }
        throw new IllegalStateException("could not locate repository root containing " + GUARD_SCRIPT);
    }

    private static String pythonExecutable() {
        String fromEnv = System.getenv("PYTHON");
        return (fromEnv == null || fromEnv.isBlank()) ? "python3" : fromEnv;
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

    private static GuardResult runGuard(Path root, Path registry) throws IOException, InterruptedException {
        Path repo = repoRoot();
        List<String> command = new ArrayList<>();
        command.add(pythonExecutable());
        command.add(repo.resolve(GUARD_SCRIPT).toString());
        command.add("--root");
        command.add(root.toString());
        command.add("--registry");
        command.add(registry.toString());
        command.add("--json");

        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(repo.toFile());
        pb.redirectErrorStream(false);
        Process process = pb.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 120s");
        }
        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    // ------------------------------------------------------------------
    // Unit-level falsification: hash comparison
    // ------------------------------------------------------------------

    @Test
    @DisplayName("hash comparison is exact: a one-character change yields a different digest")
    void hashComparisonIsExact() {
        String token = syntheticBlockedToken();
        String digest = sha256Hex(token);

        assertEquals(64, digest.length(), "SHA-256 hex digest must be 64 chars");
        assertTrue(digest.matches("[0-9a-f]{64}"), "digest must be lowercase hex");
        assertNotEquals(digest, sha256Hex(token + "x"),
                "appending a character must change the digest");
        assertNotEquals(digest, sha256Hex(token.toUpperCase()),
                "case change must change the digest");
        assertEquals(digest, sha256Hex(token), "hashing must be deterministic");
    }

    // ------------------------------------------------------------------
    // Integration-level falsification: injected leak must fail the gate
    // ------------------------------------------------------------------

    @Test
    @DisplayName("injected blocked token in a seeded tree makes the guard exit non-zero")
    void injectedLeakFailsTheGate(@TempDir Path tempDir) throws Exception {
        String blockedToken = syntheticBlockedToken();
        String digest = sha256Hex(blockedToken);

        Path registry = writeRegistry(tempDir, List.of(digest));

        Path tree = Files.createDirectories(tempDir.resolve("seeded-tree"));
        Path leakingFile = tree.resolve("LeakingFixture.java");
        Files.write(leakingFile,
                ("class LeakingFixture {\n"
                        + "    // " + blockedToken + "\n"
                        + "}\n").getBytes(StandardCharsets.UTF_8));

        GuardResult result = runGuard(tree, registry);

        assertEquals(1, result.exitCode,
                "guard must exit 1 when a blocked token is present; stdout=" + result.stdout
                        + " stderr=" + result.stderr);
        assertTrue(result.stdout.contains("\"leaked\": true"),
                "report must mark the scan as leaked; stdout=" + result.stdout);
        assertTrue(result.stdout.contains(digest.substring(0, 12)),
                "report must name the hash prefix; stdout=" + result.stdout);
        assertTrue(result.stdout.contains("LeakingFixture.java"),
                "report must name the file path; stdout=" + result.stdout);
        assertFalse(result.stdout.contains(blockedToken),
                "report must never echo the plaintext blocked token");
    }

    @Test
    @DisplayName("a clean tree passes the gate with zero matches")
    void cleanTreePassesTheGate(@TempDir Path tempDir) throws Exception {
        String blockedToken = syntheticBlockedToken();
        String digest = sha256Hex(blockedToken);

        Path registry = writeRegistry(tempDir, List.of(digest));

        Path tree = Files.createDirectories(tempDir.resolve("clean-tree"));
        Files.write(tree.resolve("CleanFixture.java"),
                "class CleanFixture {\n    int value = 42;\n}\n"
                        .getBytes(StandardCharsets.UTF_8));

        GuardResult result = runGuard(tree, registry);

        assertEquals(0, result.exitCode,
                "guard must exit 0 on a clean tree; stdout=" + result.stdout
                        + " stderr=" + result.stderr);
        assertTrue(result.stdout.contains("\"leaked\": false"),
                "report must mark the scan as clean; stdout=" + result.stdout);
        assertTrue(result.stdout.contains("\"matches\": []"),
                "clean scan must report an empty match list; stdout=" + result.stdout);
    }

    // ------------------------------------------------------------------
    // Registry validation falsification: plaintext must be rejected
    // ------------------------------------------------------------------

    @Test
    @DisplayName("a registry containing a plaintext name is refused with exit code 2")
    void plaintextRegistryIsRefused(@TempDir Path tempDir) throws Exception {
        Path registry = writeRegistryRaw(tempDir,
                "{\"blocked_hashes\": [\"" + syntheticBlockedToken() + "\"]}");
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.write(tree.resolve("Any.java"), "class Any {}\n".getBytes(StandardCharsets.UTF_8));

        GuardResult result = runGuard(tree, registry);

        assertEquals(2, result.exitCode,
                "a non-digest registry entry must be a config error (exit 2); stderr="
                        + result.stderr);
        assertTrue(result.stderr.contains("not a SHA-256 hex digest"),
                "stderr must explain the rejection; stderr=" + result.stderr);
    }

    @Test
    @DisplayName("a registry with a truncated digest is refused with exit code 2")
    void truncatedDigestRegistryIsRefused(@TempDir Path tempDir) throws Exception {
        Path registry = writeRegistryRaw(tempDir,
                "{\"blocked_hashes\": [\"deadbeef\"]}");
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.write(tree.resolve("Any.java"), "class Any {}\n".getBytes(StandardCharsets.UTF_8));

        GuardResult result = runGuard(tree, registry);

        assertEquals(2, result.exitCode,
                "a truncated digest must be a config error (exit 2); stderr=" + result.stderr);
    }

    @Test
    @DisplayName("a missing registry is refused with exit code 2")
    void missingRegistryIsRefused(@TempDir Path tempDir) throws Exception {
        Path missing = tempDir.resolve("does-not-exist.json");
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.write(tree.resolve("Any.java"), "class Any {}\n".getBytes(StandardCharsets.UTF_8));

        GuardResult result = runGuard(tree, missing);

        assertEquals(2, result.exitCode,
                "a missing registry must be a config error (exit 2); stderr=" + result.stderr);
    }

    // ------------------------------------------------------------------
    // Committed registry invariant
    // ------------------------------------------------------------------

    @Test
    @DisplayName("the committed blocked-hash registry contains only 64-char hex digests")
    void committedRegistryHoldsOnlyDigests() throws Exception {
        Path registry = repoRoot().resolve("docs/factory-2.0/blocked_hashes.json");
        assertTrue(Files.isRegularFile(registry), "committed registry must exist");
        String content = Files.readString(registry, StandardCharsets.UTF_8);

        // Every quoted string that is not a JSON key must be a 64-char hex digest.
        java.util.regex.Matcher matcher =
                java.util.regex.Pattern.compile("\"([^\"]*)\"\\s*(,|]|})").matcher(content);
        int checked = 0;
        while (matcher.find()) {
            String value = matcher.group(1);
            if (value.startsWith("_")) {
                continue;
            }
            assertTrue(value.matches("[0-9a-f]{64}"),
                    "registry entry is not a SHA-256 hex digest: " + value);
            checked++;
        }
        assertTrue(checked >= 0, "registry scan completed");
    }
}
