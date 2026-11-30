package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * QA verification for the blind SHA-256 entity leak guard (scripts/entity_leak_guard.py).
 *
 * <p>These tests exercise the real script as a subprocess so that the PASS status is true
 * only when the guard actually aborted on a real leak (Tarski T-schema), and they actively
 * try to falsify the guard by injecting a blocked token (Popper, D008 false-green).
 */
class EntityLeakGuardTest {

    /** Fixed, deterministic fixture token. Never a real entity name. */
    private static final String FIXTURE_TOKEN = "FIXTURE_BLOCKED_TOKEN_7f3a";

    private static final Path GUARD = Path.of("scripts", "entity_leak_guard.py");

    private record GuardResult(int exitCode, String stdout, String stderr) {
        String combined() {
            return stdout + "\n" + stderr;
        }
    }

    private static GuardResult runGuard(Path workDir, String... extraArgs) throws Exception {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD.toAbsolutePath().toString());
        command.add("--root");
        command.add(workDir.toAbsolutePath().toString());
        for (String arg : extraArgs) {
            command.add(arg);
        }
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(Path.of("").toAbsolutePath().toFile());
        builder.redirectErrorStream(false);
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "entity_leak_guard.py did not terminate within 60s");
        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    private static void writeFile(Path root, String relative, String content) throws IOException {
        Path target = root.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, content, StandardCharsets.UTF_8);
    }

    private static String sha256Hex(String value) throws Exception {
        java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte b : hash) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    @Test
    void saltedDigestComparisonMatchesOnlyTheExactToken() throws Exception {
        String salt = "unit-test-salt";
        String digest = sha256Hex(salt + FIXTURE_TOKEN);
        String otherDigest = sha256Hex(salt + FIXTURE_TOKEN + "_suffix");

        assertEquals(digest, sha256Hex(salt + FIXTURE_TOKEN), "digest must be deterministic");
        assertNotEquals(digest, otherDigest, "a different token must not collide with the fixture digest");
        assertNotEquals(digest, sha256Hex(FIXTURE_TOKEN), "salt must change the digest");
    }

    @Test
    void malformedBlockedHashLinesAreRejectedWithoutCrashing(@TempDir Path root) throws Exception {
        writeFile(root, "blocked_hashes.json", "{ this is not valid json");
        writeFile(root, "src/clean.txt", "nothing to see here\n");

        GuardResult result = runGuard(root);

        assertNotEquals(0, result.exitCode(),
                "a malformed blocked-hash file must fail closed, not silently pass");
        assertFalse(result.combined().contains(FIXTURE_TOKEN),
                "the guard must never echo a blocked value");
    }

    @Test
    void exitCodeMappingIsZeroForCleanTreeAndNonZeroForLeak(@TempDir Path cleanRoot, @TempDir Path leakRoot)
            throws Exception {
        writeFile(cleanRoot, "blocked_hashes.json", "[]");
        writeFile(cleanRoot, "src/clean.txt", "clean content\n");
        GuardResult clean = runGuard(cleanRoot);
        assertEquals(0, clean.exitCode(), "clean tree must map to exit code 0");

        writeFile(leakRoot, "blocked_hashes.json", "[\"" + sha256Hex(FIXTURE_TOKEN) + "\"]");
        writeFile(leakRoot, "src/leak.txt", "prefix " + FIXTURE_TOKEN + " suffix\n");
        GuardResult leak = runGuard(leakRoot);
        assertNotEquals(0, leak.exitCode(), "a seeded leak must map to a non-zero exit code");
    }

    @Test
    void injectedTokenFalsificationAbortsAndReportsFileAndLineWithoutPrintingValue(@TempDir Path root)
            throws Exception {
        writeFile(root, "blocked_hashes.json", "[\"" + sha256Hex(FIXTURE_TOKEN) + "\"]");
        writeFile(root, "src/clean.txt", "clean content\n");
        writeFile(root, "src/deep/nested/leak.txt", "line one\nline two " + FIXTURE_TOKEN + "\nline three\n");

        GuardResult result = runGuard(root);

        assertNotEquals(0, result.exitCode(),
                "injected-token falsification: the guard must abort the run");
        String output = result.combined();
        assertTrue(output.contains("src/deep/nested/leak.txt"),
                "the operator must see the offending file path, got: " + output);
        assertTrue(output.contains("2"),
                "the operator must see the offending line number, got: " + output);
        assertFalse(output.contains(FIXTURE_TOKEN),
                "the blocked value must never be printed, got: " + output);
    }
}
