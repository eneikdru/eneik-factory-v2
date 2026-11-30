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
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * QA verification for the entity leak guard (BARCAN-TAG-06).
 *
 * <p>These tests exercise the guard as an external process so that the exit-code
 * contract, the salted digest comparison and the malformed-line handling are all
 * verified against the real artifact rather than a re-implementation.
 */
class EntityLeakGuardTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    /** A token that is guaranteed not to appear in the repository sources. */
    private static final String INJECTED_TOKEN = "ZzQaInjectedLeakToken7f3a9c";

    @TempDir
    Path tempDir;

    @Test
    void saltedDigestComparisonMatchesOnlyTheSaltedValue() throws Exception {
        String salt = "unit-test-salt";
        String token = "ENT-042";
        String saltedDigest = sha256Hex(salt + token);

        assertTrue(saltedDigest.equals(sha256Hex(salt + token)),
                "salted digest must be deterministic for the same salt and token");
        assertFalse(saltedDigest.equals(sha256Hex(salt + token + "x")),
                "salted digest must not match a different token");
        assertFalse(saltedDigest.equals(sha256Hex(token)),
                "salted digest must differ from an unsalted digest of the same token");
    }

    @Test
    void malformedBlockedHashLinesAreIgnoredWithoutCrashing() throws Exception {
        Path blocked = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blocked,
                "[\n"
                        + "  {\"hash\": \"not-a-hex-digest\"},\n"
                        + "  {\"hash\": \"\"},\n"
                        + "  {},\n"
                        + "  {\"hash\": \"" + sha256Hex("clean-token") + "\"}\n"
                        + "]\n",
                StandardCharsets.UTF_8);

        Path clean = tempDir.resolve("clean.txt");
        Files.writeString(clean, "nothing to see here\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(blocked, clean);

        assertEquals(0, result.exitCode,
                "malformed blocked-hash entries must not cause a non-zero exit; stderr=" + result.stderr);
    }

    @Test
    void injectedTokenIsBlockedAndOffendingLocationIsReportedWithoutTheValue() throws Exception {
        String salt = "integration-salt";
        String saltedDigest = sha256Hex(salt + INJECTED_TOKEN);

        Path blocked = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blocked,
                "[{\"hash\": \"" + saltedDigest + "\", \"salt\": \"" + salt + "\"}]\n",
                StandardCharsets.UTF_8);

        Path leaky = tempDir.resolve("leaky.txt");
        Files.writeString(leaky,
                "line one is fine\n"
                        + "line two contains " + INJECTED_TOKEN + "\n"
                        + "line three is fine\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(blocked, leaky);

        assertTrue(result.exitCode != 0,
                "guard must exit non-zero when a blocked token is present; stdout=" + result.stdout);
        assertTrue(result.stdout.contains("leaky.txt"),
                "guard must name the offending file; stdout=" + result.stdout);
        assertTrue(result.stdout.contains("2"),
                "guard must report the offending line number; stdout=" + result.stdout);
        assertFalse(result.stdout.contains(INJECTED_TOKEN),
                "guard must never print the blocked value; stdout=" + result.stdout);
        assertFalse(result.stderr.contains(INJECTED_TOKEN),
                "guard must never print the blocked value; stderr=" + result.stderr);
    }

    @Test
    void cleanTreeIsAllowed() throws Exception {
        String salt = "integration-salt";
        String saltedDigest = sha256Hex(salt + INJECTED_TOKEN);

        Path blocked = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blocked,
                "[{\"hash\": \"" + saltedDigest + "\", \"salt\": \"" + salt + "\"}]\n",
                StandardCharsets.UTF_8);

        Path clean = tempDir.resolve("clean.txt");
        Files.writeString(clean, "ENT-001 SLOT-00\nnothing blocked here\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(blocked, clean);

        assertEquals(0, result.exitCode,
                "clean tree must be allowed; stdout=" + result.stdout + " stderr=" + result.stderr);
    }

    private ProcessResult runGuard(Path blockedHashes, Path target) throws IOException, InterruptedException {
        Path script = Path.of(GUARD_SCRIPT).toAbsolutePath();
        assertTrue(Files.exists(script), "guard script must exist at " + script);

        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toString());
        command.add("--blocked-hashes");
        command.add(blockedHashes.toAbsolutePath().toString());
        command.add("--target");
        command.add(target.toAbsolutePath().toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(Path.of("").toAbsolutePath().toFile());
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "guard process must terminate within 60s");

        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available", e);
        }
    }

    private record ProcessResult(int exitCode, String stdout, String stderr) {
        private ProcessResult {
            assertNotNull(stdout);
            assertNotNull(stderr);
        }
    }
}
