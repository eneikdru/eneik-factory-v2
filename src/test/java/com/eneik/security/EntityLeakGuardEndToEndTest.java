package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end layer of the QA pyramid: the operator journey.
 *
 * <p>The local verification runner is executed against a repository that contains a leak.
 * The run must abort before commit, and the operator must see the offending file and line
 * without the blocked value being printed.
 */
class EntityLeakGuardEndToEndTest {

    private static final String FIXED_SALT = "qa-fixed-salt-0001";

    @TempDir
    Path tempDir;

    private static String saltedDigest(String salt, String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest((salt + value).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    @Test
    void operatorJourneyAbortsBeforeCommitAndReportsLocationOnly() throws Exception {
        Path repo = tempDir.resolve("repo");
        Files.createDirectories(repo.resolve("src"));
        Files.writeString(repo.resolve("src/leaky.txt"),
                "first line\nENT-E2E-BLOCKED\nthird line\n", StandardCharsets.UTF_8);

        Path blocked = repo.resolve("blocked_hashes.json");
        Files.writeString(blocked,
                saltedDigest(FIXED_SALT, "ENT-E2E-BLOCKED") + "\n", StandardCharsets.UTF_8);

        Path script = Path.of("scripts", "entity_leak_guard.py").toAbsolutePath();
        assertTrue(Files.exists(script), "entity_leak_guard.py must exist at " + script);

        ProcessBuilder pb = new ProcessBuilder(
                "python3", script.toString(),
                "--blocked-hashes", blocked.toString(),
                "--salt", FIXED_SALT,
                "--scan", repo.toString());
        pb.directory(repo.toFile());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();

        assertEquals(1, exitCode, "the run must abort before commit");
        assertTrue(output.contains("leaky.txt"), "the offending file must be shown");
        assertTrue(output.contains("2"), "the offending line must be shown");
        assertFalse(output.contains("ENT-E2E-BLOCKED"),
                "the blocked value must never be printed to the operator");
    }

    @Test
    void operatorJourneyOnCleanRepositorySucceeds() throws Exception {
        Path repo = tempDir.resolve("clean-repo");
        Files.createDirectories(repo.resolve("src"));
        Files.writeString(repo.resolve("src/clean.txt"),
                "ENT-001 SLOT-00\n", StandardCharsets.UTF_8);

        Path blocked = repo.resolve("blocked_hashes.json");
        Files.writeString(blocked,
                saltedDigest(FIXED_SALT, "ENT-E2E-BLOCKED") + "\n", StandardCharsets.UTF_8);

        Path script = Path.of("scripts", "entity_leak_guard.py").toAbsolutePath();
        ProcessBuilder pb = new ProcessBuilder(
                "python3", script.toString(),
                "--blocked-hashes", blocked.toString(),
                "--salt", FIXED_SALT,
                "--scan", repo.toString());
        pb.directory(repo.toFile());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        process.getInputStream().readAllBytes();

        assertEquals(0, process.waitFor(), "a clean repository must pass the runner");
    }
}
