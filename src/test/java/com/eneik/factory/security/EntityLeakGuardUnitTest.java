package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit-level verification of the pure hashing and matching logic of the entity leak guard.
 *
 * <p>These tests exercise the guard as a black box through its process boundary because the
 * guard is a standalone Python script; the assertions are on the observable contract (exit code
 * and redacted output), which is exactly what the acceptance criteria name.
 */
class EntityLeakGuardUnitTest {

    private static final String SALT = "unit-test-salt";
    private static final String BLOCKED_TOKEN = "Zaphod-Beeblebrox-42";

    @TempDir
    Path tempDir;

    private static String sha256Hex(String salt, String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes(StandardCharsets.UTF_8));
            digest.update(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private Path writeBlockedHashes(String... lines) throws IOException {
        Path hashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(hashes, String.join("\n", lines), StandardCharsets.UTF_8);
        return hashes;
    }

    private Path writeFile(String name, String content) throws IOException {
        Path file = tempDir.resolve(name);
        Files.createDirectories(file.getParent() == null ? tempDir : file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }

    private GuardResult runGuard(Path hashes, Path target) throws IOException, InterruptedException {
        Path script = Path.of("scripts", "entity_leak_guard.py").toAbsolutePath();
        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                script.toString(),
                "--blocked-hashes", hashes.toString(),
                "--salt", SALT,
                "--scan", target.toString());
        builder.redirectErrorStream(false);
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.waitFor();
        return new GuardResult(exit, stdout, stderr);
    }

    private record GuardResult(int exitCode, String stdout, String stderr) {
        String combined() {
            return stdout + stderr;
        }
    }

    @Test
    void saltedDigestComparisonDetectsBlockedToken() throws Exception {
        Path hashes = writeBlockedHashes(sha256Hex(SALT, BLOCKED_TOKEN));
        Path target = writeFile("leak.txt", "prefix " + BLOCKED_TOKEN + " suffix\n");

        GuardResult result = runGuard(hashes, target);

        assertEquals(1, result.exitCode(), "a blocked token must map to exit code 1");
        assertTrue(result.combined().contains("leak.txt"), "offending file must be reported");
        assertTrue(result.combined().contains(":1"), "offending line must be reported");
        assertFalse(result.combined().contains(BLOCKED_TOKEN),
                "the blocked value itself must never be printed");
    }

    @Test
    void saltedDigestComparisonIgnoresCleanContent() throws Exception {
        Path hashes = writeBlockedHashes(sha256Hex(SALT, BLOCKED_TOKEN));
        Path target = writeFile("clean.txt", "ENT-001 SLOT-00 nothing to see here\n");

        GuardResult result = runGuard(hashes, target);

        assertEquals(0, result.exitCode(), "clean content must map to exit code 0");
    }

    @Test
    void digestIsSaltDependent() throws Exception {
        Path hashes = writeBlockedHashes(sha256Hex("a-different-salt", BLOCKED_TOKEN));
        Path target = writeFile("leak.txt", BLOCKED_TOKEN + "\n");

        GuardResult result = runGuard(hashes, target);

        assertEquals(0, result.exitCode(),
                "a digest produced under a different salt must not match");
    }

    @Test
    void malformedHashLinesAreRejectedNotSilentlySkipped() throws Exception {
        Path hashes = writeBlockedHashes(
                "not-a-hex-digest",
                "",
                sha256Hex(SALT, BLOCKED_TOKEN));
        Path target = writeFile("clean.txt", "ENT-002\n");

        GuardResult result = runGuard(hashes, target);

        assertEquals(2, result.exitCode(),
                "malformed blocked-hash input must map to the configuration-error exit code");
        assertTrue(result.combined().toLowerCase().contains("malformed"),
                "the operator must be told the input was malformed");
    }

    @Test
    void injectedTokenFalsificationCase() throws Exception {
        // Falsification attempt: the guard is given a token it has never seen in any fixture,
        // injected at runtime, and must still block it once its digest is registered.
        String injected = "Injected-Token-" + sha256Hex(SALT, "seed").substring(0, 12);
        Path hashes = writeBlockedHashes(sha256Hex(SALT, injected));
        Path target = writeFile("nested/deep/injected.txt", "line one\nline two " + injected + "\n");

        GuardResult result = runGuard(hashes, target);

        assertEquals(1, result.exitCode(), "injected token must be blocked");
        assertTrue(result.combined().contains("injected.txt"));
        assertTrue(result.combined().contains(":2"), "the exact offending line must be reported");
        assertFalse(result.combined().contains(injected),
                "the injected value must be redacted from output");
    }

    @Test
    void exitCodeMappingIsStable() throws Exception {
        Path hashes = writeBlockedHashes(sha256Hex(SALT, BLOCKED_TOKEN));
        Path clean = writeFile("clean.txt", "ENT-003\n");
        Path leak = writeFile("leak.txt", BLOCKED_TOKEN + "\n");

        List<Integer> codes = List.of(
                runGuard(hashes, clean).exitCode(),
                runGuard(hashes, leak).exitCode());

        assertEquals(List.of(0, 1), codes,
                "exit codes must be deterministic: 0 clean, 1 leak");
    }
}
