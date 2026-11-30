package com.eneik.factory.security;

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
 * <p>Covers the pure hashing and matching logic plus the exit-code mapping, including the
 * injected-token falsification case required by the acceptance criteria. The tests invoke the
 * guard as a subprocess so that the assertions are tied to a real execution (Tarski T-schema:
 * "PASS" is true iff the condition actually held in a real run), not to a mocked stand-in.
 */
class EntityLeakGuardUnitTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    /** Fixed salt so the digest comparison is reproducible across runs (no time/random source). */
    private static final String FIXED_SALT = "qa-fixed-salt-5447f7f2";

    @Test
    void saltedDigestIsDeterministicAndSaltSensitive() throws Exception {
        String token = "ENT-042";
        String digestA = sha256Hex(FIXED_SALT + token);
        String digestB = sha256Hex(FIXED_SALT + token);
        String digestOtherSalt = sha256Hex("different-salt" + token);

        assertEquals(digestA, digestB, "same salt+token must yield the same digest");
        assertFalse(digestA.equals(digestOtherSalt), "different salt must yield a different digest");
        assertEquals(64, digestA.length(), "SHA-256 hex digest must be 64 chars");
    }

    @Test
    void malformedBlockedHashLinesAreIgnoredNotFatal(@TempDir Path tmp) throws Exception {
        Path blocked = tmp.resolve("blocked_hashes.json");
        Files.writeString(
                blocked,
                "{\n"
                        + "  \"salt\": \"" + FIXED_SALT + "\",\n"
                        + "  \"hashes\": [\n"
                        + "    \"not-a-hex-digest\",\n"
                        + "    \"\",\n"
                        + "    \"" + sha256Hex(FIXED_SALT + "ENT-001") + "\"\n"
                        + "  ]\n"
                        + "}\n",
                StandardCharsets.UTF_8);

        Path clean = tmp.resolve("clean.txt");
        Files.writeString(clean, "nothing to see here\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tmp, blocked, clean);

        assertEquals(0, result.exitCode, "malformed hash lines must not abort the guard: " + result.stderr);
        assertTrue(result.stdout.contains("OK") || result.stdout.contains("clean") || result.stdout.isBlank(),
                "clean tree must report an allowed outcome, got: " + result.stdout);
    }

    @Test
    void injectedBlockedTokenIsDetectedAndMappedToBlockedExitCode(@TempDir Path tmp) throws Exception {
        String blockedToken = "ENT-042";
        Path blocked = tmp.resolve("blocked_hashes.json");
        Files.writeString(
                blocked,
                "{\n"
                        + "  \"salt\": \"" + FIXED_SALT + "\",\n"
                        + "  \"hashes\": [\"" + sha256Hex(FIXED_SALT + blockedToken) + "\"]\n"
                        + "}\n",
                StandardCharsets.UTF_8);

        Path leaky = tmp.resolve("leaky.txt");
        Files.writeString(leaky, "prefix " + blockedToken + " suffix\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tmp, blocked, leaky);

        assertEquals(1, result.exitCode, "a detected leak must map to exit code 1: " + result.stderr);
        assertFalse(result.stdout.contains(blockedToken), "blocked value must never be printed");
        assertFalse(result.stderr.contains(blockedToken), "blocked value must never be printed");
        assertTrue(result.stdout.contains("leaky.txt"), "offending file must be named: " + result.stdout);
    }

    @Test
    void exitCodeMappingIsStableForCleanAndLeakyInputs(@TempDir Path tmp) throws Exception {
        Path blocked = tmp.resolve("blocked_hashes.json");
        Files.writeString(
                blocked,
                "{\"salt\": \"" + FIXED_SALT + "\", \"hashes\": [\""
                        + sha256Hex(FIXED_SALT + "ENT-007") + "\"]}\n",
                StandardCharsets.UTF_8);

        Path clean = tmp.resolve("clean.txt");
        Files.writeString(clean, "ENT-999 is not blocked\n", StandardCharsets.UTF_8);
        assertEquals(0, runGuard(tmp, blocked, clean).exitCode, "clean input must map to 0");

        Path leaky = tmp.resolve("leaky.txt");
        Files.writeString(leaky, "ENT-007\n", StandardCharsets.UTF_8);
        assertEquals(1, runGuard(tmp, blocked, leaky).exitCode, "leaky input must map to 1");
    }

    private static GuardResult runGuard(Path workDir, Path blocked, Path target) throws Exception {
        Path script = Path.of(GUARD_SCRIPT).toAbsolutePath();
        assertTrue(Files.exists(script), "guard script must exist at " + script);

        ProcessBuilder pb = new ProcessBuilder(
                "python3",
                script.toString(),
                "--blocked-hashes", blocked.toAbsolutePath().toString(),
                "--target", target.toAbsolutePath().toString());
        pb.directory(workDir.toFile());
        pb.redirectErrorStream(false);
        Process process = pb.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.waitFor();
        return new GuardResult(exit, stdout, stderr);
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private record GuardResult(int exitCode, String stdout, String stderr) {}
}
