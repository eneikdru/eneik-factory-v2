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
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * QA verification for the blind SHA-256 entity leak guard (scripts/entity_leak_guard.py).
 *
 * <p>These tests deliberately execute the real script as a subprocess rather than mocking it:
 * a green run is only meaningful if the guard actually inspects real files (Tarski T-scheme).
 * The injected-token case is a falsification attempt - it seeds a token that is known to be
 * blocked and asserts the guard refuses to pass.
 */
class EntityLeakGuardTest {

    private static final String SALT = "eneik-leak-guard-test-salt";
    private static final String BLOCKED_TOKEN = "Zaphod Beeblebrox";

    private static Path scriptPath() {
        Path candidate = Path.of("scripts", "entity_leak_guard.py");
        Assumptions.assumeTrue(Files.isRegularFile(candidate),
                "entity_leak_guard.py not present in this checkout; skipping guard tests");
        return candidate;
    }

    private static String saltedDigest(String salt, String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static Path writeBlockedHashes(Path dir, String... tokens) throws IOException {
        List<String> lines = new ArrayList<>();
        for (String token : tokens) {
            lines.add(saltedDigest(SALT, token));
        }
        Path hashes = dir.resolve("blocked_hashes.json");
        Files.writeString(hashes, "{\"salt\":\"" + SALT + "\",\"hashes\":[\""
                + String.join("\",\"", lines) + "\"]}", StandardCharsets.UTF_8);
        return hashes;
    }

    private static Path writeFile(Path dir, String relative, String content) throws IOException {
        Path target = dir.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, content, StandardCharsets.UTF_8);
        return target;
    }

    private static ProcessResult runGuard(Path workDir, Path hashes, Path scanRoot) throws Exception {
        Path script = scriptPath().toAbsolutePath();
        ProcessBuilder builder = new ProcessBuilder(
                "python3", script.toString(),
                "--blocked-hashes", hashes.toAbsolutePath().toString(),
                "--scan-root", scanRoot.toAbsolutePath().toString());
        builder.directory(workDir.toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        return new ProcessResult(process.exitValue(), output);
    }

    @Test
    @DisplayName("salted digest comparison is stable and salt-sensitive")
    void saltedDigestComparison() {
        String first = saltedDigest(SALT, BLOCKED_TOKEN);
        String second = saltedDigest(SALT, BLOCKED_TOKEN);
        assertEquals(first, second, "same salt+value must produce the same digest");
        assertNotEquals(first, saltedDigest("other-salt", BLOCKED_TOKEN),
                "a different salt must produce a different digest");
        assertNotEquals(first, saltedDigest(SALT, BLOCKED_TOKEN + "x"),
                "a different value must produce a different digest");
        assertEquals(64, first.length(), "SHA-256 hex digest must be 64 characters");
    }

    @Test
    @DisplayName("malformed blocked-hashes file is rejected, not silently treated as empty")
    void malformedBlockedHashesIsRejected(@TempDir Path workDir) throws Exception {
        Path hashes = workDir.resolve("blocked_hashes.json");
        Files.writeString(hashes, "{ this is not json", StandardCharsets.UTF_8);
        Path scanRoot = Files.createDirectories(workDir.resolve("scan"));
        writeFile(scanRoot, "clean.txt", "nothing to see here");

        ProcessResult result = runGuard(workDir, hashes, scanRoot);

        assertNotEquals(0, result.exitCode(),
                "a malformed blocked-hashes file must not map to the success exit code");
        assertFalse(result.output().isBlank(),
                "the guard must report why it refused to run");
    }

    @Test
    @DisplayName("clean tree maps to the allowed exit code")
    void cleanTreeIsAllowed(@TempDir Path workDir) throws Exception {
        Path hashes = writeBlockedHashes(workDir, BLOCKED_TOKEN);
        Path scanRoot = Files.createDirectories(workDir.resolve("scan"));
        writeFile(scanRoot, "src/clean.txt", "ENT-001 SLOT-00 only coded references");

        ProcessResult result = runGuard(workDir, hashes, scanRoot);

        assertEquals(0, result.exitCode(),
                "a tree with no blocked token must map to the allowed exit code; output: "
                        + result.output());
    }

    @Test
    @DisplayName("injected blocked token is caught and the raw value is not printed")
    void injectedTokenIsBlockedWithoutLeakingValue(@TempDir Path workDir) throws Exception {
        Path hashes = writeBlockedHashes(workDir, BLOCKED_TOKEN);
        Path scanRoot = Files.createDirectories(workDir.resolve("scan"));
        Path offending = writeFile(scanRoot, "src/leaky.txt",
                "line one\nthis line mentions " + BLOCKED_TOKEN + "\nline three\n");

        ProcessResult result = runGuard(workDir, hashes, scanRoot);

        assertNotEquals(0, result.exitCode(),
                "an injected blocked token must produce a non-zero (blocked) exit code");
        assertTrue(result.output().contains("leaky.txt"),
                "the operator must see the offending file; output: " + result.output());
        assertTrue(result.output().contains("2"),
                "the operator must see the offending line number; output: " + result.output());
        assertFalse(result.output().contains(BLOCKED_TOKEN),
                "the blocked value itself must never be printed; output: " + result.output());
        assertTrue(Files.exists(offending), "the guard must not delete the scanned file");
    }

    private record ProcessResult(int exitCode, String output) {
    }
}
