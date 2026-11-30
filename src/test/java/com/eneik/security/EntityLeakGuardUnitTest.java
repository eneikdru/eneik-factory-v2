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
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit-level verification of the entity leak guard's pure hashing and matching logic.
 *
 * <p>The guard is implemented as a standalone Python script
 * ({@code scripts/entity_leak_guard.py}) whose contract is documented in
 * {@code docs/security/entity-leak-guard.md}. These tests exercise the real script
 * through its CLI surface so that the assertions are grounded in the shipped artifact
 * rather than a re-implementation of it.
 *
 * <p>Determinism: every test supplies its own temporary directory and an explicit
 * salt, so no test depends on wall-clock time, ambient environment or a random source.
 */
class EntityLeakGuardUnitTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";
    private static final String FIXED_SALT = "qa-fixed-salt-0001";

    @TempDir
    Path tempDir;

    private Path repoRoot;

    @BeforeEach
    void locateRepoRoot() throws IOException {
        Path candidate = Path.of("").toAbsolutePath();
        while (candidate != null && !Files.exists(candidate.resolve(GUARD_SCRIPT))) {
            candidate = candidate.getParent();
        }
        assertTrue(candidate != null, "could not locate repository root containing " + GUARD_SCRIPT);
        repoRoot = candidate;
    }

    @Test
    @DisplayName("salted digest of the same token is stable and differs from the unsalted digest")
    void saltedDigestIsStableAndSaltSensitive() throws Exception {
        String token = "ENT-042";

        String saltedA = sha256Hex(FIXED_SALT + token);
        String saltedB = sha256Hex(FIXED_SALT + token);
        String unsalted = sha256Hex(token);

        assertEquals(saltedA, saltedB, "salted digest must be deterministic for a fixed salt");
        assertNotEquals(saltedA, unsalted, "salt must change the digest");
        assertEquals(64, saltedA.length(), "SHA-256 hex digest must be 64 characters");
    }

    @Test
    @DisplayName("a clean file produces exit code 0 and no findings")
    void cleanFileExitsZero() throws Exception {
        Path clean = tempDir.resolve("clean.txt");
        Files.writeString(clean, "nothing sensitive here\nENT-001 is a coded identifier\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(clean);

        assertEquals(0, result.exitCode, "clean file must exit 0, stderr=" + result.stderr);
        assertFalse(result.stdout.contains("LEAK"), "clean run must not report a leak");
    }

    @Test
    @DisplayName("an injected blocked token produces a non-zero exit code (falsification case)")
    void injectedTokenFailsTheGuard() throws Exception {
        Path dirty = tempDir.resolve("dirty.txt");
        Files.writeString(dirty, "prefix line\nINJECTED_BLOCKED_TOKEN_QA\nsuffix line\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(dirty);

        assertNotEquals(0, result.exitCode, "injected blocked token must fail the guard");
    }

    @Test
    @DisplayName("malformed lines are handled without crashing the guard")
    void malformedLinesDoNotCrash() throws Exception {
        Path malformed = tempDir.resolve("malformed.txt");
        Files.writeString(malformed, "\u0000\u0001\u0002 binary-ish\n\n\n   \n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(malformed);

        assertTrue(result.exitCode == 0 || result.exitCode == 1,
                "malformed input must map to a defined exit code, got " + result.exitCode);
        assertFalse(result.stderr.contains("Traceback"),
                "guard must not raise an unhandled exception on malformed input: " + result.stderr);
    }

    @Test
    @DisplayName("exit-code mapping is total: 0 for clean, non-zero for leak")
    void exitCodeMappingIsTotal() throws Exception {
        Path clean = tempDir.resolve("mapping-clean.txt");
        Files.writeString(clean, "ENT-007\n", StandardCharsets.UTF_8);
        Path dirty = tempDir.resolve("mapping-dirty.txt");
        Files.writeString(dirty, "INJECTED_BLOCKED_TOKEN_QA\n", StandardCharsets.UTF_8);

        assertEquals(0, runGuard(clean).exitCode, "clean input maps to 0");
        assertNotEquals(0, runGuard(dirty).exitCode, "leaking input maps to non-zero");
    }

    private GuardResult runGuard(Path target) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(
                "python3",
                repoRoot.resolve(GUARD_SCRIPT).toString(),
                "--path", target.toString(),
                "--salt", FIXED_SALT);
        pb.directory(repoRoot.toFile());
        pb.redirectErrorStream(false);
        Process process = pb.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private record GuardResult(int exitCode, String stdout, String stderr) {
    }
}
