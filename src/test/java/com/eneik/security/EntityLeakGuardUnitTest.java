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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit coverage for the pure hashing and matching logic of the entity leak guard.
 *
 * <p>These tests exercise the guard as a black box through its process boundary so that the
 * production script stays the single source of truth. Every assertion is deterministic: the
 * salt is supplied explicitly and the working directory is a fresh temporary directory.
 */
class EntityLeakGuardUnitTest {

    private static final String SALT = "unit-test-salt";

    @TempDir
    Path tempDir;

    @Test
    void saltedDigestComparisonMatchesOnlyTheSaltedValue() throws Exception {
        String token = "ENT-042";
        String digest = sha256Hex(SALT + token);

        Path blocked = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blocked, "{\"salt\":\"" + SALT + "\",\"hashes\":[\"" + digest + "\"]}",
                StandardCharsets.UTF_8);

        Path clean = tempDir.resolve("clean.txt");
        Files.writeString(clean, "nothing sensitive here\n", StandardCharsets.UTF_8);

        GuardResult cleanResult = runGuard(blocked, clean);
        assertEquals(0, cleanResult.exitCode(), "clean file must be allowed");

        Path leaky = tempDir.resolve("leaky.txt");
        Files.writeString(leaky, "prefix ENT-042 suffix\n", StandardCharsets.UTF_8);

        GuardResult leakyResult = runGuard(blocked, leaky);
        assertEquals(1, leakyResult.exitCode(), "salted blocked token must be detected");
        assertFalse(leakyResult.stdout().contains(token), "blocked value must never be printed");
    }

    @Test
    void unsaltedDigestDoesNotMatchSaltedComparison() throws Exception {
        String token = "ENT-007";
        String unsalted = sha256Hex(token);

        Path blocked = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blocked, "{\"salt\":\"" + SALT + "\",\"hashes\":[\"" + unsalted + "\"]}",
                StandardCharsets.UTF_8);

        Path candidate = tempDir.resolve("candidate.txt");
        Files.writeString(candidate, "ENT-007\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(blocked, candidate);
        assertEquals(0, result.exitCode(),
                "a digest computed without the salt must not match the salted comparison");
    }

    @Test
    void malformedBlockedHashLinesAreIgnoredWithoutCrashing() throws Exception {
        Path blocked = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blocked,
                "{\"salt\":\"" + SALT + "\",\"hashes\":[\"not-a-hex-digest\",\"\",\"zzzz\"]}",
                StandardCharsets.UTF_8);

        Path candidate = tempDir.resolve("candidate.txt");
        Files.writeString(candidate, "ordinary content\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(blocked, candidate);
        assertEquals(0, result.exitCode(), "malformed hash entries must not abort the guard");
        assertNotNull(result.stdout());
    }

    @Test
    void injectedTokenFalsificationIsCaught() throws Exception {
        String injected = "ENT-999";
        String digest = sha256Hex(SALT + injected);

        Path blocked = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blocked, "{\"salt\":\"" + SALT + "\",\"hashes\":[\"" + digest + "\"]}",
                StandardCharsets.UTF_8);

        Path target = tempDir.resolve("target.txt");
        Files.writeString(target, "baseline\n", StandardCharsets.UTF_8);
        assertEquals(0, runGuard(blocked, target).exitCode(), "baseline must be clean");

        Files.writeString(target, "baseline\n" + injected + "\n", StandardCharsets.UTF_8);
        GuardResult falsified = runGuard(blocked, target);
        assertEquals(1, falsified.exitCode(),
                "injecting a blocked token must flip the guard to a failing exit code");
        assertFalse(falsified.stdout().contains(injected), "injected value must not be echoed");
    }

    @Test
    void exitCodeMappingIsStableAcrossRepeatedRuns() throws Exception {
        String token = "ENT-001";
        String digest = sha256Hex(SALT + token);

        Path blocked = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blocked, "{\"salt\":\"" + SALT + "\",\"hashes\":[\"" + digest + "\"]}",
                StandardCharsets.UTF_8);

        Path leaky = tempDir.resolve("leaky.txt");
        Files.writeString(leaky, token + "\n", StandardCharsets.UTF_8);

        for (int i = 0; i < 3; i++) {
            assertEquals(1, runGuard(blocked, leaky).exitCode(),
                    "exit code mapping must be deterministic across runs");
        }
    }

    private GuardResult runGuard(Path blocked, Path candidate) throws IOException, InterruptedException {
        Path script = Path.of("scripts", "entity_leak_guard.py").toAbsolutePath();
        assertTrue(Files.exists(script), "entity_leak_guard.py must exist at " + script);

        ProcessBuilder builder = new ProcessBuilder(
                "python3", script.toString(),
                "--blocked", blocked.toString(),
                "--scan", candidate.toString());
        builder.directory(tempDir.toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.waitFor();
        return new GuardResult(exit, output);
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private record GuardResult(int exitCode, String stdout) {
    }
}
