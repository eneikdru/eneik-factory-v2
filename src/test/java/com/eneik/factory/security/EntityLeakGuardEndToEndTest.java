package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end operator journey: running the local verification runner against a
 * repository that contains a leak must abort before commit, and the operator
 * must see the offending file and line number without the blocked value being
 * printed.
 */
class EntityLeakGuardEndToEndTest {

    private static final String FIXED_SALT = "e2e-salt-7";

    private static String sha256Hex(String salt, String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes(StandardCharsets.UTF_8));
            digest.update(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static Path guardScript() {
        Path candidate = Path.of("scripts", "entity_leak_guard.py");
        assertTrue(Files.exists(candidate), "entity_leak_guard.py must exist at " + candidate);
        return candidate;
    }

    @Test
    void operatorSeesOffendingFileAndLineWithoutBlockedValue(@TempDir Path tempDir) throws Exception {
        Path blocked = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blocked,
                "[{\"hash\": \"" + sha256Hex(FIXED_SALT, "ENT-055") + "\"}]\n",
                StandardCharsets.UTF_8);

        Path repo = Files.createDirectories(tempDir.resolve("repo"));
        Path offending = repo.resolve("offending.txt");
        Files.writeString(offending, "first line\nsecond line\nENT-055\nfourth line\n",
                StandardCharsets.UTF_8);

        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(guardScript().toString());
        command.add("--blocked-hashes");
        command.add(blocked.toString());
        command.add("--salt");
        command.add(FIXED_SALT);
        command.add("--scan");
        command.add(repo.toString());
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.waitFor();

        assertTrue(exit != 0, "the run must abort (non-zero exit) before commit");
        assertTrue(output.contains("offending.txt"),
                "the operator must see the offending file name: " + output);
        assertTrue(output.contains("3"),
                "the operator must see the offending line number: " + output);
        assertFalse(output.contains("ENT-055"),
                "the blocked value must never be printed: " + output);
    }
}
