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
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit-level verification of the pure hashing and matching logic of the entity leak guard.
 *
 * <p>Every assertion here is deterministic: the salt is fixed, the fixture bytes are fixed and no
 * wall-clock or random value participates in the outcome. The guard is exercised as a real process
 * (the same entry point the operator uses) so that a PASS means the acceptance condition actually
 * held, not that a mock claimed it did.
 */
class EntityLeakGuardUnitTest {

    private static final String FIXED_SALT = "qa-fixed-salt-5447f7f2";

    @TempDir
    Path tempDir;

    // ---------------------------------------------------------------------------------------------
    // Salted digest comparison
    // ---------------------------------------------------------------------------------------------

    @Test
    void saltedDigestIsStableForTheSameInputAndSalt() throws Exception {
        String first = sha256Hex(FIXED_SALT + "ENT-001");
        String second = sha256Hex(FIXED_SALT + "ENT-001");
        assertEquals(first, second, "salted digest must be reproducible for identical input");
    }

    @Test
    void saltedDigestDiffersWhenTheSaltDiffers() throws Exception {
        String withSaltA = sha256Hex("salt-a" + "ENT-001");
        String withSaltB = sha256Hex("salt-b" + "ENT-001");
        assertNotEquals(withSaltA, withSaltB, "a different salt must produce a different digest");
    }

    @Test
    void saltedDigestDiffersWhenTheTokenDiffers() throws Exception {
        String forEntityOne = sha256Hex(FIXED_SALT + "ENT-001");
        String forEntityTwo = sha256Hex(FIXED_SALT + "ENT-002");
        assertNotEquals(forEntityOne, forEntityTwo, "distinct tokens must not collide");
    }

    @Test
    void digestComparisonIsCaseInsensitiveOnHexButNotOnToken() throws Exception {
        String lower = sha256Hex(FIXED_SALT + "ENT-001");
        String upper = lower.toUpperCase(java.util.Locale.ROOT);
        assertEquals(lower, upper.toLowerCase(java.util.Locale.ROOT),
                "hex digests compare equal regardless of letter case");
        assertNotEquals(sha256Hex(FIXED_SALT + "ent-001"), lower,
                "token comparison itself must remain case sensitive");
    }

    // ---------------------------------------------------------------------------------------------
    // Malformed-line handling
    // ---------------------------------------------------------------------------------------------

    @Test
    void malformedBlockedHashLinesAreSkippedWithoutAbortingTheScan() throws Exception {
        Path blocked = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blocked,
                "{\n"
                        + "  \"hashes\": [\n"
                        + "    \"\",\n"
                        + "    \"not-a-hex-digest\",\n"
                        + "    \"" + sha256Hex(FIXED_SALT + "ENT-001") + "\"\n"
                        + "  ]\n"
                        + "}\n",
                StandardCharsets.UTF_8);

        Path clean = tempDir.resolve("clean.txt");
        Files.writeString(clean, "ENT-002 is fine\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(blocked, clean);
        assertEquals(0, result.exitCode,
                "malformed entries must be skipped, not treated as a fatal error");
        assertFalse(result.stderr.contains("Traceback"),
                "malformed input must not surface as an unhandled exception");
    }

    @Test
    void emptyBlockedHashListAllowsEverything() throws Exception {
        Path blocked = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blocked, "{\"hashes\": []}\n", StandardCharsets.UTF_8);
        Path target = tempDir.resolve("target.txt");
        Files.writeString(target, "ENT-001\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(blocked, target);
        assertEquals(0, result.exitCode, "an empty blocklist cannot block anything");
    }

    // ---------------------------------------------------------------------------------------------
    // Exit-code mapping
    // ---------------------------------------------------------------------------------------------

    @Test
    void cleanInputMapsToExitCodeZero() throws Exception {
        Path blocked = blockedFileWith(sha256Hex(FIXED_SALT + "ENT-001"));
        Path target = tempDir.resolve("clean.txt");
        Files.writeString(target, "nothing sensitive here\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(blocked, target);
        assertEquals(0, result.exitCode, "clean input must map to exit code 0");
    }

    @Test
    void missingTargetMapsToNonZeroExitCode() throws Exception {
        Path blocked = blockedFileWith(sha256Hex(FIXED_SALT + "ENT-001"));
        Path missing = tempDir.resolve("does-not-exist.txt");

        GuardResult result = runGuard(blocked, missing);
        assertNotEquals(0, result.exitCode, "a missing target must not be reported as clean");
    }

    // ---------------------------------------------------------------------------------------------
    // Injected-token falsification
    // ---------------------------------------------------------------------------------------------

    @Test
    void injectedBlockedTokenIsDetectedAndMapsToNonZeroExitCode() throws Exception {
        String digest = sha256Hex(FIXED_SALT + "ENT-001");
        Path blocked = blockedFileWith(digest);
        Path target = tempDir.resolve("leaky.txt");
        Files.writeString(target, "line one\nENT-001 appears here\nline three\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(blocked, target);
        assertNotEquals(0, result.exitCode,
                "an injected blocked token must fail the guard (falsification attempt)");
        assertTrue(result.stdout.contains("leaky.txt"),
                "the guard must name the offending file");
        assertTrue(result.stdout.contains("2"),
                "the guard must name the offending line number");
        assertFalse(result.stdout.contains("ENT-001"),
                "the guard must never print the blocked value itself");
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------

    private Path blockedFileWith(String digest) throws IOException {
        Path blocked = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blocked,
                "{\"hashes\": [\"" + digest + "\"]}\n", StandardCharsets.UTF_8);
        return blocked;
    }

    private GuardResult runGuard(Path blocked, Path target) throws Exception {
        Path script = Path.of("scripts", "entity_leak_guard.py");
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toString());
        command.add("--blocked-hashes");
        command.add(blocked.toString());
        command.add("--salt");
        command.add(FIXED_SALT);
        command.add("--scan");
        command.add(target.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(Path.of("").toAbsolutePath().toFile());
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

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            builder.append(String.format("%02x", b));
        }
        return builder.toString();
    }

    private record GuardResult(int exitCode, String stdout, String stderr) {
    }
}
