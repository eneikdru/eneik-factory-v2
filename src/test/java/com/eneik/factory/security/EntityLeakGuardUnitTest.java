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
 * Unit-level verification of the pure hashing and matching logic of the
 * entity leak guard script.
 *
 * <p>The guard is a standalone Python script ({@code scripts/entity_leak_guard.py}).
 * These tests exercise it as a black box through its documented CLI contract so
 * that the assertions are made against the real process exit code and real
 * stderr output, never against a mocked claim of success (Tarski T-schema).
 */
class EntityLeakGuardUnitTest {

    private static final String FIXED_SALT = "test-salt-0000";

    private static Path guardScript() {
        Path candidate = Path.of("scripts", "entity_leak_guard.py");
        assertTrue(Files.exists(candidate), "entity_leak_guard.py must exist at " + candidate);
        return candidate;
    }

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

    private static ProcessResult runGuard(List<String> args) throws IOException, InterruptedException {
        List<String> command = new java.util.ArrayList<>();
        command.add("python3");
        command.add(guardScript().toString());
        command.addAll(args);
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(false);
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.waitFor();
        return new ProcessResult(exit, stdout, stderr);
    }

    @Test
    void saltedDigestComparisonMatchesOnlyTheSameSaltAndValue() {
        String digest = sha256Hex(FIXED_SALT, "ENT-042");
        assertEquals(digest, sha256Hex(FIXED_SALT, "ENT-042"),
                "same salt and value must produce the same digest");
        assertFalse(digest.equals(sha256Hex("other-salt", "ENT-042")),
                "a different salt must produce a different digest");
        assertFalse(digest.equals(sha256Hex(FIXED_SALT, "ENT-043")),
                "a different value must produce a different digest");
    }

    @Test
    void malformedBlockedHashLinesAreSkippedWithoutCrashing(@TempDir Path tempDir) throws Exception {
        Path blocked = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blocked, "[\n  {\"hash\": \"not-a-hex-digest\"},\n  {\"hash\": \""
                + sha256Hex(FIXED_SALT, "ENT-007") + "\"}\n]\n", StandardCharsets.UTF_8);
        Path target = tempDir.resolve("clean.txt");
        Files.writeString(target, "nothing sensitive here\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(List.of(
                "--blocked-hashes", blocked.toString(),
                "--salt", FIXED_SALT,
                "--scan", target.toString()));

        assertEquals(0, result.exitCode,
                "a malformed hash entry must be skipped, not abort the run: " + result.stderr);
    }

    @Test
    void exitCodeMappingIsZeroForCleanAndNonZeroForLeak(@TempDir Path tempDir) throws Exception {
        Path blocked = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blocked, "[{\"hash\": \"" + sha256Hex(FIXED_SALT, "ENT-001") + "\"}]\n",
                StandardCharsets.UTF_8);

        Path clean = tempDir.resolve("clean.txt");
        Files.writeString(clean, "ENT-002 is fine\n", StandardCharsets.UTF_8);
        ProcessResult cleanResult = runGuard(List.of(
                "--blocked-hashes", blocked.toString(),
                "--salt", FIXED_SALT,
                "--scan", clean.toString()));
        assertEquals(0, cleanResult.exitCode, "clean input must map to exit code 0");

        Path leaky = tempDir.resolve("leaky.txt");
        Files.writeString(leaky, "prefix ENT-001 suffix\n", StandardCharsets.UTF_8);
        ProcessResult leakyResult = runGuard(List.of(
                "--blocked-hashes", blocked.toString(),
                "--salt", FIXED_SALT,
                "--scan", leaky.toString()));
        assertTrue(leakyResult.exitCode != 0, "a leak must map to a non-zero exit code");
    }

    @Test
    void injectedTokenFalsificationCaseIsDetected(@TempDir Path tempDir) throws Exception {
        // Falsification attempt: deliberately inject a blocked token into an
        // otherwise clean file and prove the guard does NOT silently pass.
        Path blocked = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blocked, "[{\"hash\": \"" + sha256Hex(FIXED_SALT, "ENT-086") + "\"}]\n",
                StandardCharsets.UTF_8);

        Path target = tempDir.resolve("injected.txt");
        Files.writeString(target, "line one\nENT-086\nline three\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(List.of(
                "--blocked-hashes", blocked.toString(),
                "--salt", FIXED_SALT,
                "--scan", target.toString()));

        assertTrue(result.exitCode != 0,
                "injected blocked token must be detected (falsification case)");
        assertFalse(result.stderr.contains("ENT-086"),
                "the blocked value itself must never be printed to stderr");
    }

    private record ProcessResult(int exitCode, String stdout, String stderr) {
    }
}
