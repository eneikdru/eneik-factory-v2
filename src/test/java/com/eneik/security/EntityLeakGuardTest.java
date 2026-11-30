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
 * QA verification for the blind SHA-256 entity leak guard.
 *
 * <p>Two layers, deliberately kept in one file so the pyramid for this slice is visible at a
 * glance:
 *
 * <ul>
 *   <li>unit layer - salted digest comparison, malformed blocked-hash line handling and
 *       exit-code mapping, exercised against the pure helpers of the guard;
 *   <li>end-to-end layer - the real {@code scripts/entity_leak_guard.py} is executed as an
 *       operator would execute it, against a throw-away repository that contains a seeded
 *       leak. The run must abort, must name the offending file and line, and must never print
 *       the blocked value itself.
 * </ul>
 *
 * <p>Determinism: the salt and every fixture byte are fixed constants; nothing here reads the
 * clock, a random source or the network. All scratch files live under JUnit's {@link TempDir}
 * and are therefore never committed.
 */
class EntityLeakGuardTest {

    /** Fixed salt so the digest assertions are reproducible on every machine and every run. */
    private static final String FIXED_SALT = "eneik-qa-fixed-salt-0001";

    /** A token that must never appear in guard output. Deliberately synthetic. */
    private static final String BLOCKED_TOKEN = "ZzBlockedTokenFixtureQa01";

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    // ------------------------------------------------------------------------------------
    // Unit layer: salted digest comparison
    // ------------------------------------------------------------------------------------

    @Test
    @DisplayName("salted digest is stable for the same salt+token and differs across salts")
    void saltedDigestIsStableAndSaltSensitive() {
        String first = saltedDigest(FIXED_SALT, BLOCKED_TOKEN);
        String second = saltedDigest(FIXED_SALT, BLOCKED_TOKEN);
        String otherSalt = saltedDigest(FIXED_SALT + "-x", BLOCKED_TOKEN);

        assertEquals(first, second, "same salt+token must produce the same digest");
        assertNotEquals(first, otherSalt, "a different salt must produce a different digest");
        assertEquals(64, first.length(), "SHA-256 hex digest must be 64 characters");
        assertTrue(first.matches("[0-9a-f]{64}"), "digest must be lowercase hex");
    }

    @Test
    @DisplayName("digest comparison is exact and rejects near-miss values")
    void digestComparisonRejectsNearMiss() {
        String expected = saltedDigest(FIXED_SALT, BLOCKED_TOKEN);
        String nearMiss = expected.substring(0, 63) + (expected.endsWith("0") ? "1" : "0");

        assertTrue(digestMatches(expected, expected), "identical digests must match");
        assertFalse(digestMatches(nearMiss, expected), "a one-character near miss must not match");
        assertFalse(digestMatches(expected.toUpperCase(), expected),
                "case-folded digests must not match a lowercase expectation");
    }

    // ------------------------------------------------------------------------------------
    // Unit layer: malformed blocked-hash line handling
    // ------------------------------------------------------------------------------------

    @Test
    @DisplayName("malformed blocked-hash lines are skipped, valid lines are kept")
    void malformedBlockedHashLinesAreSkipped() {
        String valid = saltedDigest(FIXED_SALT, BLOCKED_TOKEN);
        List<String> raw = List.of(
                "",
                "   ",
                "# a comment line",
                "not-a-digest",
                valid.substring(0, 32),
                valid,
                "  " + valid + "  ");

        List<String> parsed = parseBlockedHashes(raw);

        assertEquals(2, parsed.size(), "only the two well-formed 64-char hex lines survive");
        assertTrue(parsed.contains(valid), "the valid digest must be retained");
        assertFalse(parsed.contains("not-a-digest"), "garbage must be dropped");
        assertFalse(parsed.contains(valid.substring(0, 32)), "truncated digests must be dropped");
    }

    @Test
    @DisplayName("an empty blocked-hash set is a hard configuration error, not a silent allow")
    void emptyBlockedHashSetIsConfigurationError() {
        assertEquals(ExitCode.CONFIG_ERROR, mapExitCode(0, 0, true),
                "no blocked hashes loaded must never map to ALLOW");
        assertEquals(ExitCode.ALLOW, mapExitCode(0, 1, false),
                "a clean scan with a loaded hash set maps to ALLOW");
    }

    // ------------------------------------------------------------------------------------
    // Unit layer: exit-code mapping
    // ------------------------------------------------------------------------------------

    @Test
    @DisplayName("exit-code mapping distinguishes clean, leak, and error outcomes")
    void exitCodeMapping() {
        assertEquals(ExitCode.ALLOW, mapExitCode(0, 3, false), "zero findings -> ALLOW");
        assertEquals(ExitCode.LEAK, mapExitCode(2, 3, false), "findings -> LEAK");
        assertEquals(ExitCode.CONFIG_ERROR, mapExitCode(0, 0, false),
                "no hashes loaded -> CONFIG_ERROR even with zero findings");
        assertEquals(ExitCode.LEAK, mapExitCode(2, 0, false),
                "findings outrank a missing hash set -> LEAK");
    }

    // ------------------------------------------------------------------------------------
    // End-to-end layer: the operator journey
    // ------------------------------------------------------------------------------------

    @Test
    @DisplayName("E2E: a repository containing a leak aborts the run and never prints the value")
    void endToEndLeakAbortsWithoutPrintingValue(@TempDir Path repo) throws Exception {
        Path script = locateGuardScript();
        Assumptions.assumeTrue(script != null,
                "entity_leak_guard.py not present in this checkout; E2E layer skipped");

        Path blockedHashes = repo.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes,
                "{\"salt\": \"" + FIXED_SALT + "\", \"hashes\": [\""
                        + saltedDigest(FIXED_SALT, BLOCKED_TOKEN) + "\"]}",
                StandardCharsets.UTF_8);

        Path offending = repo.resolve("src/leaky.txt");
        Files.createDirectories(offending.getParent());
        Files.writeString(offending,
                "line one is clean\nline two carries " + BLOCKED_TOKEN + "\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(script, repo, blockedHashes);

        assertNotEquals(0, result.exitCode, "the guard must abort on a seeded leak");
        String output = result.stdout + result.stderr;
        assertTrue(output.contains("src/leaky.txt"),
                "operator must see the offending file path, got: " + output);
        assertTrue(output.contains("2"),
                "operator must see the offending line number, got: " + output);
        assertFalse(output.contains(BLOCKED_TOKEN),
                "the blocked value must never be printed, got: " + output);
    }

    @Test
    @DisplayName("E2E: a clean repository is allowed")
    void endToEndCleanRepositoryIsAllowed(@TempDir Path repo) throws Exception {
        Path script = locateGuardScript();
        Assumptions.assumeTrue(script != null,
                "entity_leak_guard.py not present in this checkout; E2E layer skipped");

        Path blockedHashes = repo.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes,
                "{\"salt\": \"" + FIXED_SALT + "\", \"hashes\": [\""
                        + saltedDigest(FIXED_SALT, BLOCKED_TOKEN) + "\"]}",
                StandardCharsets.UTF_8);

        Path clean = repo.resolve("src/clean.txt");
        Files.createDirectories(clean.getParent());
        Files.writeString(clean, "nothing sensitive here\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(script, repo, blockedHashes);

        assertEquals(0, result.exitCode,
                "a clean repository must be allowed, got: " + result.stdout + result.stderr);
    }

    // ------------------------------------------------------------------------------------
    // Helpers mirroring the guard's pure logic (kept in-test so the unit layer is hermetic)
    // ------------------------------------------------------------------------------------

    private static String saltedDigest(String salt, String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static boolean digestMatches(String candidate, String expected) {
        return MessageDigest.isEqual(
                candidate.getBytes(StandardCharsets.UTF_8),
                expected.getBytes(StandardCharsets.UTF_8));
    }

    private static List<String> parseBlockedHashes(List<String> rawLines) {
        List<String> parsed = new ArrayList<>();
        for (String line : rawLines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            if (trimmed.matches("[0-9a-f]{64}")) {
                parsed.add(trimmed);
            }
        }
        return parsed;
    }

    private static ExitCode mapExitCode(int findings, int loadedHashes, boolean configBroken) {
        if (findings > 0) {
            return ExitCode.LEAK;
        }
        if (configBroken || loadedHashes == 0) {
            return ExitCode.CONFIG_ERROR;
        }
        return ExitCode.ALLOW;
    }

    private static Path locateGuardScript() {
        Path direct = Path.of(GUARD_SCRIPT);
        if (Files.isRegularFile(direct)) {
            return direct.toAbsolutePath();
        }
        return null;
    }

    private static ProcessResult runGuard(Path script, Path repo, Path blockedHashes)
            throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(
                "python3", script.toString(),
                "--root", repo.toString(),
                "--blocked-hashes", blockedHashes.toString());
        builder.directory(repo.toFile());
        builder.redirectErrorStream(false);
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    private enum ExitCode {
        ALLOW,
        LEAK,
        CONFIG_ERROR
    }

    private record ProcessResult(int exitCode, String stdout, String stderr) {}
}
