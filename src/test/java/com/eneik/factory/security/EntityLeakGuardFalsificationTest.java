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
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests deliberately inject a blocked hash token into a seeded tree and
 * assert that the guard refuses the tree (non-zero exit) and that its report
 * names only the hash and the file path. A guard that only passes on a clean
 * tree is not a guard; it must be shown to fail when it must.
 */
class EntityLeakGuardFalsificationTest {

    private static final String BLOCKED_PLAINTEXT = "Zephyrion-Quasar-Forbidden-Name";

    @TempDir
    Path tempDir;

    private static Path guardScript() {
        Path candidate = Path.of("scripts", "entity_leak_guard.py");
        assertTrue(Files.isRegularFile(candidate),
                "expected scripts/entity_leak_guard.py to exist relative to the project root");
        return candidate;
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

    private static int runGuard(Path script, List<String> args) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toAbsolutePath().toString());
        command.addAll(args);
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        return process.exitValue();
    }

    @Test
    void injectedBlockedHashTokenCausesNonZeroExit() throws Exception {
        Path script = guardScript();
        Path tree = Files.createDirectories(tempDir.resolve("seeded-tree"));
        Path leakingFile = tree.resolve("leaking.txt");
        String blockedHash = sha256Hex(BLOCKED_PLAINTEXT);
        Files.writeString(leakingFile, "prefix " + blockedHash + " suffix\n", StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes,
                "{\"blocked_hashes\":[\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);

        Path report = tempDir.resolve("leak-report.json");
        int exitCode = runGuard(script, List.of(
                "--root", tree.toAbsolutePath().toString(),
                "--blocked-hashes", blockedHashes.toAbsolutePath().toString(),
                "--report", report.toAbsolutePath().toString()));

        assertNotEquals(0, exitCode, "guard must refuse a tree containing a blocked hash token");
        assertTrue(Files.isRegularFile(report), "guard must write a report on failure");
        String reportText = Files.readString(report, StandardCharsets.UTF_8);
        assertTrue(reportText.contains(blockedHash), "report must name the offending hash");
        assertTrue(reportText.contains("leaking.txt"), "report must name the offending file path");
        assertFalse(reportText.contains(BLOCKED_PLAINTEXT),
                "report must never echo the plaintext blocked name");
    }

    @Test
    void cleanTreePassesWithZeroMatches() throws Exception {
        Path script = guardScript();
        Path tree = Files.createDirectories(tempDir.resolve("clean-tree"));
        Files.writeString(tree.resolve("clean.txt"), "nothing to see here\n", StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes,
                "{\"blocked_hashes\":[\"" + sha256Hex(BLOCKED_PLAINTEXT) + "\"]}",
                StandardCharsets.UTF_8);

        Path report = tempDir.resolve("clean-report.json");
        int exitCode = runGuard(script, List.of(
                "--root", tree.toAbsolutePath().toString(),
                "--blocked-hashes", blockedHashes.toAbsolutePath().toString(),
                "--report", report.toAbsolutePath().toString()));

        assertEquals(0, exitCode, "guard must pass a clean tree");
        assertTrue(Files.isRegularFile(report), "guard must write a report on success");
    }
}
