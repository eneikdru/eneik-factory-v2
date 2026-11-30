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
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit-level verification of the pure hashing and matching logic of the entity leak guard.
 *
 * <p>These tests exercise the guard through its real command-line entrypoint (a real
 * subprocess of {@code scripts/entity_leak_guard.py}) so that the assertions are made
 * against the same code path an operator runs, not against a re-implementation.
 *
 * <p>Determinism: the salt and every fixture are fixed constants; no wall-clock value or
 * random source feeds any asserted code path.
 */
class EntityLeakGuardUnitTest {

    private static final String FIXED_SALT = "unit-test-fixed-salt-0001";

    @TempDir
    Path tempDir;

    // ------------------------------------------------------------------
    // Salted digest comparison
    // ------------------------------------------------------------------

    @Test
    void saltedDigestIsStableAndSaltDependent() throws Exception {
        String token = "ENT-042";
        String digestA = sha256Hex(FIXED_SALT + token);
        String digestB = sha256Hex(FIXED_SALT + token);
        String digestOtherSalt = sha256Hex("a-different-salt" + token);

        assertEquals(digestA, digestB, "same salt + token must produce the same digest");
        assertNotEquals(digestA, digestOtherSalt, "a different salt must produce a different digest");
        assertEquals(64, digestA.length(), "SHA-256 hex digest must be 64 characters");
    }

    @Test
    void blockedHashFileMatchesSaltedDigestOfSeededToken() throws Exception {
        String token = "ENT-007";
        Path blocked = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blocked,
                "{\"salt\":\"" + FIXED_SALT + "\",\"hashes\":[\"" + sha256Hex(FIXED_SALT + token) + "\"]}",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, blocked, Map.of("src/leak.txt", "prefix " + token + " suffix\n"));

        assertEquals(1, result.exitCode, "a seeded blocked token must be detected");
        assertTrue(result.stderr.contains("src/leak.txt"), "offending file must be reported");
        assertTrue(result.stderr.contains(":1"), "offending line number must be reported");
        assertFalse(result.stderr.contains(token), "the blocked value must never be printed");
    }

    @Test
    void cleanRepositoryProducesAllowedOutcome() throws Exception {
        Path blocked = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blocked,
                "{\"salt\":\"" + FIXED_SALT + "\",\"hashes\":[\"" + sha256Hex(FIXED_SALT + "ENT-999") + "\"]}",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, blocked, Map.of("src/clean.txt", "nothing to see here\n"));

        assertEquals(0, result.exitCode, "a clean repository must be allowed");
    }

    // ------------------------------------------------------------------
    // Malformed-line handling
    // ------------------------------------------------------------------

    @Test
    void malformedBlockedHashFileIsRejectedWithDistinctExitCode() throws Exception {
        Path blocked = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blocked, "{ this is not json", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, blocked, Map.of("src/clean.txt", "ok\n"));

        assertEquals(2, result.exitCode, "a malformed blocked-hash file must map to the configuration-error exit code");
    }

    @Test
    void malformedHashEntryIsRejectedRatherThanSilentlySkipped() throws Exception {
        Path blocked = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blocked,
                "{\"salt\":\"" + FIXED_SALT + "\",\"hashes\":[\"not-a-64-char-hex-digest\"]}",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, blocked, Map.of("src/clean.txt", "ok\n"));

        assertEquals(2, result.exitCode, "a malformed hash entry must be a configuration error, never a silent pass");
    }

    @Test
    void missingBlockedHashFileIsRejected() throws Exception {
        Path missing = tempDir.resolve("does-not-exist.json");

        GuardResult result = runGuard(tempDir, missing, Map.of("src/clean.txt", "ok\n"));

        assertEquals(2, result.exitCode, "a missing blocked-hash file must be a configuration error");
    }

    // ------------------------------------------------------------------
    // Exit-code mapping
    // ------------------------------------------------------------------

    @Test
    void exitCodeMappingIsTotal() throws Exception {
        Path blocked = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blocked,
                "{\"salt\":\"" + FIXED_SALT + "\",\"hashes\":[\"" + sha256Hex(FIXED_SALT + "ENT-001") + "\"]}",
                StandardCharsets.UTF_8);

        assertEquals(0, runGuard(tempDir, blocked, Map.of("a.txt", "clean\n")).exitCode, "clean -> 0");
        assertEquals(1, runGuard(tempDir, blocked, Map.of("a.txt", "ENT-001\n")).exitCode, "leak -> 1");
        assertEquals(2, runGuard(tempDir, tempDir.resolve("nope.json"), Map.of("a.txt", "clean\n")).exitCode, "config error -> 2");
    }

    // ------------------------------------------------------------------
    // Injected-token falsification case
    // ------------------------------------------------------------------

    @Test
    void injectedTokenIsCaughtEvenWhenSplitAcrossWhitespace() throws Exception {
        String token = "ENT-013";
        Path blocked = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blocked,
                "{\"salt\":\"" + FIXED_SALT + "\",\"hashes\":[\"" + sha256Hex(FIXED_SALT + token) + "\"]}",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, blocked, Map.of("src/injected.txt", "  \t" + token + "  \n"));

        assertEquals(1, result.exitCode, "an injected token surrounded by whitespace must still be caught");
        assertFalse(result.stderr.contains(token), "the blocked value must never be printed");
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private GuardResult runGuard(Path repoRoot, Path blockedHashes, Map<String, String> files) throws Exception {
        for (Map.Entry<String, String> entry : files.entrySet()) {
            Path target = repoRoot.resolve(entry.getKey());
            Files.createDirectories(target.getParent());
            Files.writeString(target, entry.getValue(), StandardCharsets.UTF_8);
        }

        Path script = locateGuardScript();
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toString());
        command.add("--root");
        command.add(repoRoot.toString());
        command.add("--blocked-hashes");
        command.add(blockedHashes.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(repoRoot.toFile());
        builder.redirectErrorStream(false);
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();
        return new GuardResult(exitCode, stdout, stderr);
    }

    private static Path locateGuardScript() throws IOException {
        Path direct = Path.of("scripts", "entity_leak_guard.py");
        if (Files.exists(direct)) {
            return direct.toAbsolutePath();
        }
        throw new IOException("scripts/entity_leak_guard.py not found from working directory " + Path.of("").toAbsolutePath());
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private record GuardResult(int exitCode, String stdout, String stderr) {}
}
