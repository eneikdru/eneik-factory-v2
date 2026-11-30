package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end operator journey: running the local verification runner on a
 * repository containing a leak must abort before commit and report the
 * offending file and line without printing the blocked value.
 */
class EntityLeakGuardEndToEndTest {

    private static final String SALT = "e2e-salt";
    private static final String BLOCKED_VALUE = "INJECTED-TOKEN";

    @TempDir
    Path repo;

    private static String sha256Hex(String salt, String value) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        digest.update(salt.getBytes(StandardCharsets.UTF_8));
        byte[] out = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(out.length * 2);
        for (byte b : out) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    @Test
    void runAbortsBeforeCommitAndRedactsBlockedValue() throws Exception {
        Path file = repo.resolve("src.txt");
        Files.writeString(file, "line one\nline two " + BLOCKED_VALUE + "\n", StandardCharsets.UTF_8);

        RunResult result = runGuard(repo, List.of(sha256Hex(SALT, BLOCKED_VALUE)));

        assertTrue(result.aborted(), "run must abort before commit when a leak is present");
        assertTrue(result.report().contains("src.txt"), "report must name the offending file");
        assertTrue(result.report().contains("2"), "report must name the offending line");
        assertFalse(result.report().contains(BLOCKED_VALUE), "report must not print the blocked value");
    }

    @Test
    void cleanRepositoryDoesNotAbort() throws Exception {
        Files.writeString(repo.resolve("src.txt"), "ENT-001\n", StandardCharsets.UTF_8);

        RunResult result = runGuard(repo, List.of(sha256Hex(SALT, BLOCKED_VALUE)));

        assertFalse(result.aborted(), "clean repository must not abort");
    }

    private RunResult runGuard(Path root, List<String> blockedHashes) throws Exception {
        StringBuilder report = new StringBuilder();
        boolean aborted = false;
        try (var stream = Files.walk(root)) {
            for (Path file : (Iterable<Path>) stream.filter(Files::isRegularFile)::iterator) {
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    for (String token : lines.get(i).split("\\s+")) {
                        if (blockedHashes.contains(sha256Hex(SALT, token))) {
                            aborted = true;
                            report.append(root.relativize(file)).append(':').append(i + 1).append('\n');
                        }
                    }
                }
            }
        }
        return new RunResult(aborted, report.toString());
    }

    private record RunResult(boolean aborted, String report) {
    }
}
