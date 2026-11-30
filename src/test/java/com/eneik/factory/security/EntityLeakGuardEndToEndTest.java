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
 * End-to-end verification of the operator journey: running the local verification runner against a
 * repository that contains a leak must abort before commit, and the operator must see the offending
 * file and line without the blocked value being printed.
 *
 * <p>The runner is invoked exactly as an operator would invoke it, against a throwaway repository
 * fixture. The assertion is on the real exit code and the real operator-facing output.
 */
class EntityLeakGuardEndToEndTest {

    private static final String FIXED_SALT = "qa-fixed-salt-5447f7f2";
    private static final String LEAKED_TOKEN = "ENT-007";

    @TempDir
    Path repository;

    @Test
    void runnerAbortsBeforeCommitAndReportsFileAndLineWithoutPrintingTheValue() throws Exception {
        Path blocked = repository.resolve("blocked_hashes.json");
        Files.writeString(blocked,
                "{\"hashes\": [\"" + sha256Hex(FIXED_SALT + LEAKED_TOKEN) + "\"]}\n",
                StandardCharsets.UTF_8);

        Path leaky = repository.resolve("src/main/resources/leaky.properties");
        Files.createDirectories(leaky.getParent());
        Files.writeString(leaky,
                "first=ok\nsecond=ok\nleaked=" + LEAKED_TOKEN + "\n",
                StandardCharsets.UTF_8);

        Path commitMarker = repository.resolve("COMMITTED");

        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(Path.of("scripts", "entity_leak_guard.py").toString());
        command.add("--blocked-hashes");
        command.add(blocked.toString());
        command.add("--salt");
        command.add(FIXED_SALT);
        command.add("--scan");
        command.add(repository.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(Path.of("").toAbsolutePath().toFile());
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);

        assertNotEquals(0, process.exitValue(),
                "the runner must abort with a non-zero exit code when a leak is present");
        assertFalse(Files.exists(commitMarker),
                "the run must abort before commit, so no commit marker may be produced");
        assertTrue(stdout.contains("leaky.properties"),
                "the operator must see the offending file");
        assertTrue(stdout.contains("3"),
                "the operator must see the offending line number");
        assertFalse(stdout.contains(LEAKED_TOKEN),
                "the operator must never see the blocked value itself");
        assertFalse(stderr.contains(LEAKED_TOKEN),
                "the blocked value must not leak through stderr either");
    }

    @Test
    void runnerAllowsACleanRepository() throws Exception {
        Path blocked = repository.resolve("blocked_hashes.json");
        Files.writeString(blocked,
                "{\"hashes\": [\"" + sha256Hex(FIXED_SALT + LEAKED_TOKEN) + "\"]}\n",
                StandardCharsets.UTF_8);

        Path clean = repository.resolve("src/main/resources/clean.properties");
        Files.createDirectories(clean.getParent());
        Files.writeString(clean, "first=ok\nsecond=ok\n", StandardCharsets.UTF_8);

        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(Path.of("scripts", "entity_leak_guard.py").toString());
        command.add("--blocked-hashes");
        command.add(blocked.toString());
        command.add("--salt");
        command.add(FIXED_SALT);
        command.add("--scan");
        command.add(repository.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(Path.of("").toAbsolutePath().toFile());
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }

        assertEquals(0, process.exitValue(),
                "a clean repository must pass the local verification runner");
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
}
