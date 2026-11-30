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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * QA verification for the entity leak guard (BARCAN-TAG-06).
 *
 * <p>The guard is a standalone Python script; these tests exercise it as a black box through its
 * documented CLI contract (exit codes and stdout) so that the zero-leak guarantee is demonstrated
 * by a real process run rather than asserted. All fixtures are deterministic: the salt and the
 * blocked-token set are fixed literals, no clock or random source feeds any assertion.
 */
class EntityLeakGuardTest {

    private static final String FIXED_SALT = "qa-fixed-salt-0001";

    /** A token that is NOT in the blocked set; used to prove the guard does not over-block. */
    private static final String CLEAN_TOKEN = "ENT-042";

    /** A token that IS in the blocked set; used as the falsification input. */
    private static final String BLOCKED_TOKEN = "BlockedPersonName";

    private static Path guardScript() {
        Path candidate = Path.of("scripts", "entity_leak_guard.py");
        assertTrue(Files.exists(candidate), "guard script must exist at " + candidate.toAbsolutePath());
        return candidate;
    }

    private static String sha256Hex(String salt, String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update((salt + value).getBytes(StandardCharsets.UTF_8));
            byte[] out = digest.digest();
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static Path writeBlockedHashes(Path dir, String salt, List<String> blockedValues) throws IOException {
        List<String> lines = new ArrayList<>();
        for (String value : blockedValues) {
            lines.add(sha256Hex(salt, value));
        }
        Path file = dir.resolve("blocked_hashes.json");
        Files.writeString(file, "{\"salt\":\"" + salt + "\",\"hashes\":[\""
                + String.join("\",\"", lines) + "\"]}", StandardCharsets.UTF_8);
        return file;
    }

    private static Path writeFile(Path dir, String name, String content) throws IOException {
        Path file = dir.resolve(name);
        Files.createDirectories(file.getParent() == null ? dir : file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }

    private static ProcessResult runGuard(Path script, Path blockedHashes, Path target) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(
                "python3", script.toString(),
                "--blocked-hashes", blockedHashes.toString(),
                "--target", target.toString());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "guard process must terminate within 60s");
        return new ProcessResult(process.exitValue(), output);
    }

    private record ProcessResult(int exitCode, String output) {}

    @Test
    void saltedDigestComparisonIsStableAndSaltDependent() {
        String first = sha256Hex(FIXED_SALT, BLOCKED_TOKEN);
        String second = sha256Hex(FIXED_SALT, BLOCKED_TOKEN);
        String otherSalt = sha256Hex("different-salt", BLOCKED_TOKEN);

        assertEquals(first, second, "same salt and value must produce the same digest");
        assertFalse(first.equals(otherSalt), "digest must depend on the salt");
        assertEquals(64, first.length(), "SHA-256 hex digest must be 64 characters");
    }

    @Test
    void cleanBranchIsAllowed(@TempDir Path dir) throws Exception {
        Path blocked = writeBlockedHashes(dir, FIXED_SALT, List.of(BLOCKED_TOKEN));
        Path target = writeFile(dir, "clean.txt", "entity " + CLEAN_TOKEN + " is fine\n");

        ProcessResult result = runGuard(guardScript(), blocked, target);

        assertEquals(0, result.exitCode(),
                "clean input must exit 0, got output: " + result.output());
    }

    @Test
    void injectedBlockedTokenIsRejectedAndValueIsNotPrinted(@TempDir Path dir) throws Exception {
        Path blocked = writeBlockedHashes(dir, FIXED_SALT, List.of(BLOCKED_TOKEN));
        Path target = writeFile(dir, "leak.txt", "line one\nleaked: " + BLOCKED_TOKEN + "\nline three\n");

        ProcessResult result = runGuard(guardScript(), blocked, target);

        assertTrue(result.exitCode() != 0,
                "injected blocked token must produce a non-zero exit, got: " + result.output());
        assertFalse(result.output().contains(BLOCKED_TOKEN),
                "guard must not echo the blocked value in its output");
        assertTrue(result.output().contains("leak.txt"),
                "guard must name the offending file, got: " + result.output());
    }

    @Test
    void malformedBlockedHashesFileFailsClosed(@TempDir Path dir) throws Exception {
        Path blocked = writeFile(dir, "blocked_hashes.json", "{ this is not valid json");
        Path target = writeFile(dir, "clean.txt", "entity " + CLEAN_TOKEN + "\n");

        ProcessResult result = runGuard(guardScript(), blocked, target);

        assertTrue(result.exitCode() != 0,
                "malformed blocked-hash file must fail closed with non-zero exit, got: " + result.output());
    }

    @Test
    void missingTargetFailsClosed(@TempDir Path dir) throws Exception {
        Path blocked = writeBlockedHashes(dir, FIXED_SALT, List.of(BLOCKED_TOKEN));
        Path missing = dir.resolve("does-not-exist.txt");

        ProcessResult result = runGuard(guardScript(), blocked, missing);

        assertTrue(result.exitCode() != 0,
                "missing target must fail closed with non-zero exit, got: " + result.output());
    }
}
