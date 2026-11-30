package com.eneik.factory.security;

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
 * End-to-end operator journey for the leak guard: a repository containing a leak must abort
 * the local verification run before commit, and the operator must see the offending file and
 * line without the blocked value being printed.
 */
class EntityLeakGuardEndToEndTest {

    private static final String FIXTURE_TOKEN = "FIXTURE_E2E_BLOCKED_TOKEN_c41b";

    private static final Path GUARD = Path.of("scripts", "entity_leak_guard.py");

    private record GuardResult(int exitCode, String output) {}

    private static GuardResult runGuard(Path workDir) throws Exception {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD.toAbsolutePath().toString());
        command.add("--root");
        command.add(workDir.toAbsolutePath().toString());
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(Path.of("").toAbsolutePath().toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "entity_leak_guard.py did not terminate within 60s");
        return new GuardResult(process.exitValue(), output);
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
    void operatorJourneyAbortsBeforeCommitOnLeakAndShowsLocationOnly(@TempDir Path root) throws Exception {
        writeFile(root, "blocked_hashes.json", "[\"" + sha256Hex(FIXTURE_TOKEN) + "\"]");
        writeFile(root, "src/clean.txt", "clean content\n");
        writeFile(root, "src/leaky.txt", "first line\nsecond line contains " + FIXTURE_TOKEN + "\n");

        GuardResult result = runGuard(root);

        assertNotEquals(0, result.exitCode(),
                "the verification run must abort before commit when a leak is present");
        assertTrue(result.output().contains("src/leaky.txt"),
                "operator must see the offending file, got: " + result.output());
        assertTrue(result.output().contains("2"),
                "operator must see the offending line number, got: " + result.output());
        assertFalse(result.output().contains(FIXTURE_TOKEN),
                "the blocked value must never be printed, got: " + result.output());
    }

    @Test
    void operatorJourneySucceedsOnCleanRepository(@TempDir Path root) throws Exception {
        writeFile(root, "blocked_hashes.json", "[]");
        writeFile(root, "src/clean.txt", "clean content\n");

        GuardResult result = runGuard(root);

        assertTrue(result.exitCode() == 0,
                "a clean repository must allow the run to proceed, got exit " + result.exitCode());
    }
}
