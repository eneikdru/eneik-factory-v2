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
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification suite for the blind entity leak guard.
 *
 * <p>These tests deliberately inject blocked tokens into a seeded tree and assert that the guard
 * fails when it must. A guard that only passes on a clean tree is not verified; it is merely
 * unexercised. Every assertion here is on a real subprocess exit code and on the real report
 * contents produced by {@code scripts/entity_leak_guard.py}.</p>
 *
 * <p>Determinism: the blocked token is a fixed literal, its digest is computed with SHA-256 in the
 * test, and no randomness or wall-clock value feeds any asserted path.</p>
 */
class EntityLeakGuardFalsificationTest {

    private static final String BLOCKED_TOKEN = "falsification-blocked-token-7f3a";

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @Test
    void sha256OfBlockedTokenIsStableAndLowercaseHex() {
        String digest = sha256Hex(BLOCKED_TOKEN);
        assertEquals(64, digest.length(), "SHA-256 hex digest must be 64 characters");
        assertEquals(digest.toLowerCase(Locale.ROOT), digest, "digest must be lowercase hex");
        assertEquals(digest, sha256Hex(BLOCKED_TOKEN), "digest must be deterministic");
        assertNotEquals(digest, sha256Hex(BLOCKED_TOKEN + "-other"), "distinct inputs must differ");
    }

    @Test
    void guardRejectsNonHexBlockedHashEntry(@TempDir Path tempDir) throws Exception {
        Path repo = seedRepository(tempDir);
        Path hashes = repo.resolve("docs/factory-2.0/blocked_hashes.json");
        Files.createDirectories(hashes.getParent());
        Files.writeString(
                hashes,
                "{\n  \"blocked_hashes\": [\"" + BLOCKED_TOKEN + "\"]\n}\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(repo);

        assertNotEquals(0, result.exitCode(), "guard must refuse a plaintext blocked name entry");
        assertTrue(
                result.combinedOutput().toLowerCase(Locale.ROOT).contains("hash"),
                "refusal must mention the hash requirement, output was: " + result.combinedOutput());
    }

    @Test
    void guardFailsWhenBlockedHashTokenIsInjectedIntoTree(@TempDir Path tempDir) throws Exception {
        Path repo = seedRepository(tempDir);
        String digest = sha256Hex(BLOCKED_TOKEN);
        writeBlockedHashes(repo, List.of(digest));

        Path leaking = repo.resolve("src/main/resources/leaking-fixture.txt");
        Files.createDirectories(leaking.getParent());
        Files.writeString(leaking, "harmless prefix " + BLOCKED_TOKEN + " harmless suffix\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(repo);

        assertNotEquals(0, result.exitCode(), "guard must return non-zero on an injected blocked token");
        String output = result.combinedOutput();
        assertTrue(output.contains(digest), "report must name the blocked hash, output was: " + output);
        assertTrue(
                output.contains("leaking-fixture.txt"),
                "report must name the offending file path, output was: " + output);
        assertFalse(
                output.contains(BLOCKED_TOKEN),
                "report must never echo the plaintext blocked name, output was: " + output);
    }

    @Test
    void guardPassesOnCleanSeededTree(@TempDir Path tempDir) throws Exception {
        Path repo = seedRepository(tempDir);
        writeBlockedHashes(repo, List.of(sha256Hex(BLOCKED_TOKEN)));

        Path clean = repo.resolve("src/main/resources/clean-fixture.txt");
        Files.createDirectories(clean.getParent());
        Files.writeString(clean, "nothing blocked lives here\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(repo);

        assertEquals(0, result.exitCode(), "guard must pass on a clean tree, output was: " + result.combinedOutput());
    }

    @Test
    void guardFailsWhenBlockedHashAppearsInFileName(@TempDir Path tempDir) throws Exception {
        Path repo = seedRepository(tempDir);
        String digest = sha256Hex(BLOCKED_TOKEN);
        writeBlockedHashes(repo, List.of(digest));

        Path dir = repo.resolve("src/main/resources");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("leak-" + BLOCKED_TOKEN + ".txt"), "content\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(repo);

        assertNotEquals(0, result.exitCode(), "guard must catch a blocked token in a file name");
        assertTrue(
                result.combinedOutput().contains(digest),
                "report must name the blocked hash, output was: " + result.combinedOutput());
    }

    private static Path seedRepository(Path tempDir) throws IOException {
        Path repo = tempDir.resolve("repo");
        Files.createDirectories(repo.resolve("scripts"));
        Files.createDirectories(repo.resolve("docs/factory-2.0"));
        Files.createDirectories(repo.resolve("src/main/resources"));
        Path source = Path.of(GUARD_SCRIPT);
        if (!Files.exists(source)) {
            throw new IllegalStateException("guard script not found at " + source.toAbsolutePath());
        }
        Files.copy(source, repo.resolve(GUARD_SCRIPT));
        return repo;
    }

    private static void writeBlockedHashes(Path repo, List<String> hashes) throws IOException {
        Path target = repo.resolve("docs/factory-2.0/blocked_hashes.json");
        Files.createDirectories(target.getParent());
        StringBuilder json = new StringBuilder("{\n  \"blocked_hashes\": [");
        for (int i = 0; i < hashes.size(); i++) {
            if (i > 0) {
                json.append(", ");
            }
            json.append('"').append(hashes.get(i)).append('"');
        }
        json.append("]\n}\n");
        Files.writeString(target, json.toString(), StandardCharsets.UTF_8);
    }

    private static GuardResult runGuard(Path repo) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD_SCRIPT);
        command.add("--repo-root");
        command.add(repo.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(repo.toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("guard did not finish within 60s, output was: " + output);
        }
        return new GuardResult(process.exitValue(), output);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private record GuardResult(int exitCode, String combinedOutput) {}
}
