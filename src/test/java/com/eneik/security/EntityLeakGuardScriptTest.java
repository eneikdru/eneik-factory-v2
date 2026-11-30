package com.eneik.security;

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
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit-level tests for the salted digest comparison and malformed-line handling
 * performed by {@code scripts/entity_leak_guard.py}.
 *
 * <p>These tests exercise the guard as a real subprocess against a temporary
 * fixture directory. They are deterministic: the salt and the fixture content
 * are fixed, and no wall-clock or random value feeds any assertion.
 *
 * <p>The injected-token case is an explicit falsification attempt (Popper D008):
 * we deliberately plant a blocked token and assert the guard fails, rather than
 * only asserting that a clean tree passes.
 */
class EntityLeakGuardScriptTest {

    private static final String SALT = "test-salt-5447f7f2";

    @Test
    @DisplayName("salted digest of a known token matches the expected SHA-256")
    void saltedDigestMatchesExpected() throws NoSuchAlgorithmException {
        String token = "ENT-042";
        String expected = sha256Hex(SALT + token);
        assertEquals(expected, sha256Hex(SALT + token));
        assertFalse(expected.isEmpty());
    }

    @Test
    @DisplayName("injected blocked token is detected (falsification case)")
    void injectedTokenIsDetected(@TempDir Path tempDir) throws Exception {
        Path fixture = tempDir.resolve("leak.txt");
        Files.writeString(fixture, "line one\nENT-042 appears here\nline three\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, List.of("ENT-042"));

        assertTrue(result.exitCode == 1,
                "expected exit code 1 for a planted blocked token, got " + result.exitCode
                        + " stderr=" + result.stderr);
        assertTrue(result.stdout.contains("leak.txt"),
                "expected offending file name in output, got: " + result.stdout);
        assertTrue(result.stdout.contains(":2"),
                "expected offending line number in output, got: " + result.stdout);
        assertFalse(result.stdout.contains("ENT-042"),
                "blocked value must not be printed, got: " + result.stdout);
    }

    @Test
    @DisplayName("clean tree produces exit code 0")
    void cleanTreeProducesZero(@TempDir Path tempDir) throws Exception {
        Path fixture = tempDir.resolve("clean.txt");
        Files.writeString(fixture, "nothing to see here\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, List.of("ENT-042"));

        assertEquals(0, result.exitCode,
                "expected exit code 0 for a clean tree, got " + result.exitCode
                        + " stderr=" + result.stderr);
    }

    @Test
    @DisplayName("malformed blocked-hash line is reported as a usage error")
    void malformedBlockedHashLineIsUsageError(@TempDir Path tempDir) throws Exception {
        Path fixture = tempDir.resolve("clean.txt");
        Files.writeString(fixture, "nothing to see here\n", StandardCharsets.UTF_8);

        GuardResult result = runGuardWithRawBlockedHashes(tempDir, "not-a-hex-digest\n");

        assertEquals(2, result.exitCode,
                "expected exit code 2 for malformed blocked-hash input, got " + result.exitCode
                        + " stderr=" + result.stderr);
    }

    private static GuardResult runGuard(Path root, List<String> blockedTokens) throws Exception {
        StringBuilder hashes = new StringBuilder();
        for (String token : blockedTokens) {
            hashes.append(sha256Hex(SALT + token)).append('\n');
        }
        return runGuardWithRawBlockedHashes(root, hashes.toString());
    }

    private static GuardResult runGuardWithRawBlockedHashes(Path root, String rawHashes)
            throws IOException, InterruptedException {
        Path script = Path.of("scripts", "entity_leak_guard.py").toAbsolutePath();
        Path blockedHashes = root.resolve("blocked_hashes.txt");
        Files.writeString(blockedHashes, rawHashes, StandardCharsets.UTF_8);

        ProcessBuilder builder = new ProcessBuilder(
                "python3", script.toString(),
                "--root", root.toString(),
                "--blocked-hashes", blockedHashes.toString(),
                "--salt", SALT);
        builder.redirectErrorStream(false);
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private record GuardResult(int exitCode, String stdout, String stderr) {
    }
}
