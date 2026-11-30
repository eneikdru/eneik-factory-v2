package com.eneik.factory.registry;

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
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>The guard is driven as a real subprocess against a seeded tree that
 * deliberately contains a blocked token. The test asserts the guard actually
 * fails (non-zero exit) and that its report names only the hash and the file
 * path - never the plaintext token. The blocked token is generated inside the
 * test's temporary directory, so no plaintext blocked name is committed to the
 * repository.</p>
 */
class EntityLeakGuardTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    @Test
    void guardRejectsInjectedBlockedTokenAndReportsOnlyHashAndPath() throws Exception {
        String blockedToken = "blocked-token-" + System.nanoTime();
        String blockedHash = sha256Hex(blockedToken);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes,
                "{\"blocked_hashes\": [\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);

        Path leakingTree = Files.createDirectories(tempDir.resolve("tree"));
        Path leakingFile = leakingTree.resolve("leaking.txt");
        Files.writeString(leakingFile, "prefix " + blockedToken + " suffix", StandardCharsets.UTF_8);

        Path report = tempDir.resolve("leak-report.json");

        ProcessResult result = runGuard(leakingTree, blockedHashes, report);

        assertNotEquals(0, result.exitCode, "guard must fail on an injected blocked token");
        assertTrue(Files.exists(report), "guard must write a report on failure");

        String reportText = Files.readString(report, StandardCharsets.UTF_8);
        assertTrue(reportText.contains(blockedHash), "report must name the offending hash");
        assertTrue(reportText.contains("leaking.txt"), "report must name the offending file path");
        assertFalse(reportText.contains(blockedToken), "report must never echo the plaintext token");
    }

    @Test
    void guardPassesOnCleanTree() throws Exception {
        String blockedToken = "blocked-token-" + System.nanoTime();
        String blockedHash = sha256Hex(blockedToken);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes,
                "{\"blocked_hashes\": [\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);

        Path cleanTree = Files.createDirectories(tempDir.resolve("clean"));
        Files.writeString(cleanTree.resolve("clean.txt"), "nothing sensitive here", StandardCharsets.UTF_8);

        Path report = tempDir.resolve("clean-report.json");

        ProcessResult result = runGuard(cleanTree, blockedHashes, report);

        assertEquals(0, result.exitCode, "guard must pass on a clean tree: " + result.output);
    }

    private ProcessResult runGuard(Path tree, Path blockedHashes, Path report) throws IOException, InterruptedException {
        Path script = Path.of(GUARD_SCRIPT).toAbsolutePath();
        assertTrue(Files.exists(script), "guard script must exist at " + script);

        ProcessBuilder builder = new ProcessBuilder(
                "python3", script.toString(),
                "--root", tree.toAbsolutePath().toString(),
                "--blocked-hashes", blockedHashes.toAbsolutePath().toString(),
                "--report", report.toAbsolutePath().toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output;
        try (Stream<String> lines = process.inputReader(StandardCharsets.UTF_8).lines()) {
            output = lines.collect(Collectors.joining("\n"));
        }
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("guard subprocess did not finish in time");
        }
        return new ProcessResult(process.exitValue(), output);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static final class ProcessResult {
        private final int exitCode;
        private final String output;

        private ProcessResult(int exitCode, String output) {
            this.exitCode = exitCode;
            this.output = output;
        }
    }
}
