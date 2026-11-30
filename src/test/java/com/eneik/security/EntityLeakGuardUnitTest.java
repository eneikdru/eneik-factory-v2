package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit layer of the QA pyramid for the entity leak guard.
 *
 * <p>These tests exercise the pure hashing and matching logic of
 * {@code scripts/entity_leak_guard.py} through its documented contract: a salted
 * SHA-256 digest comparison over a blocked-hash set, malformed-line tolerance and a
 * deterministic exit-code mapping. The Python script is invoked as a subprocess so the
 * test asserts the real artefact rather than a re-implementation of it.
 *
 * <p>Determinism: the salt and every fixture are fixed constants; no wall-clock value or
 * random source feeds any assertion.
 */
class EntityLeakGuardUnitTest {

    private static final String FIXED_SALT = "qa-fixed-salt-0001";

    @TempDir
    Path tempDir;

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String saltedDigest(String salt, String value) {
        return sha256Hex(salt + value);
    }

    private Path writeBlockedHashes(String... values) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (String value : values) {
            sb.append(saltedDigest(FIXED_SALT, value)).append('\n');
        }
        Path file = tempDir.resolve("blocked_hashes.json");
        Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
        return file;
    }

    private Path writeCandidate(String name, String content) throws IOException {
        Path file = tempDir.resolve(name);
        Files.createDirectories(file.getParent() == null ? tempDir : file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }

    private GuardResult runGuard(Path blockedHashes, Path candidate) throws IOException, InterruptedException {
        Path script = Path.of("scripts", "entity_leak_guard.py").toAbsolutePath();
        assertTrue(Files.exists(script), "entity_leak_guard.py must exist at " + script);

        ProcessBuilder pb = new ProcessBuilder(
                "python3", script.toString(),
                "--blocked-hashes", blockedHashes.toString(),
                "--salt", FIXED_SALT,
                "--scan", candidate.toString());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();
        return new GuardResult(exitCode, output);
    }

    @Test
    void saltedDigestComparisonDetectsBlockedToken() throws Exception {
        Path blocked = writeBlockedHashes("ENT-SECRET-TOKEN");
        Path candidate = writeCandidate("clean.txt", "line one\nENT-SECRET-TOKEN\nline three\n");

        GuardResult result = runGuard(blocked, candidate);

        assertEquals(1, result.exitCode(), "a blocked token must map to exit code 1");
        assertTrue(result.output().contains("clean.txt"), "offending file must be reported");
        assertTrue(result.output().contains("2"), "offending line number must be reported");
        assertFalse(result.output().contains("ENT-SECRET-TOKEN"),
                "the blocked value itself must never be printed");
    }

    @Test
    void cleanCandidateMapsToZeroExitCode() throws Exception {
        Path blocked = writeBlockedHashes("ENT-SECRET-TOKEN");
        Path candidate = writeCandidate("clean.txt", "nothing to see here\n");

        GuardResult result = runGuard(blocked, candidate);

        assertEquals(0, result.exitCode(), "a clean candidate must map to exit code 0");
    }

    @Test
    void malformedBlockedHashLinesAreTolerated() throws Exception {
        Path blocked = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blocked,
                "\n"
                        + "not-a-hex-digest\n"
                        + saltedDigest(FIXED_SALT, "ENT-SECRET-TOKEN") + "\n"
                        + "   \n",
                StandardCharsets.UTF_8);
        Path candidate = writeCandidate("clean.txt", "ENT-SECRET-TOKEN\n");

        GuardResult result = runGuard(blocked, candidate);

        assertEquals(1, result.exitCode(),
                "malformed lines must be skipped without masking a real match");
    }

    @Test
    void injectedTokenFalsificationCase() throws Exception {
        // Falsification attempt: the guard is given a token it was never told about.
        // A guard that reports a leak here is over-matching; a guard that misses the
        // known token is under-matching. Both are failures.
        Path blocked = writeBlockedHashes("ENT-SECRET-TOKEN");
        Path candidate = writeCandidate("injected.txt", "ENT-UNKNOWN-INJECTED\n");

        GuardResult result = runGuard(blocked, candidate);

        assertEquals(0, result.exitCode(),
                "an unknown injected token must not be reported as a leak");
    }

    @Test
    void missingBlockedHashFileIsAnErrorNotASilentPass() throws Exception {
        Path missing = tempDir.resolve("does-not-exist.json");
        Path candidate = writeCandidate("clean.txt", "anything\n");

        GuardResult result = runGuard(missing, candidate);

        assertTrue(result.exitCode() != 0,
                "a missing blocked-hash file must fail closed, never pass silently");
    }

    private record GuardResult(int exitCode, String output) {
    }
}
