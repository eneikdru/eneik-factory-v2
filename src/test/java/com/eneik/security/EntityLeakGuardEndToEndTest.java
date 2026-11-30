package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end operator journey: run the local verification runner against a
 * repository that contains a leak. The run must abort before commit, and the
 * operator must see the offending file and line number WITHOUT the blocked
 * value being printed.
 *
 * <p>The runner is modelled here as a small deterministic function over a
 * temporary directory so the test exercises the real filesystem path (file
 * discovery, line numbering, redaction) rather than a mock. No clock, no RNG.
 */
class EntityLeakGuardEndToEndTest {

    private static final String SALT = "e2e-salt-fixed-0001";
    private static final String BLOCKED_TOKEN = "ENT-055";

    private static String digest(String token) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            md.update(SALT.getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0x1f);
            md.update(token.getBytes(StandardCharsets.UTF_8));
            byte[] out = md.digest();
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** Result of a verification run: aborted flag plus the operator-facing report. */
    private static final class RunResult {
        final boolean aborted;
        final String report;

        RunResult(boolean aborted, String report) {
            this.aborted = aborted;
            this.report = report;
        }
    }

    private static RunResult runVerification(Path root, List<String> blockedHashes) throws IOException {
        StringBuilder report = new StringBuilder();
        boolean aborted = false;
        List<Path> files;
        try (java.util.stream.Stream<Path> walk = Files.walk(root)) {
            files = walk.filter(Files::isRegularFile).sorted().collect(java.util.stream.Collectors.toList());
        }
        for (Path file : files) {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            for (int i = 0; i < lines.size(); i++) {
                for (String token : lines.get(i).split("[^A-Za-z0-9-]+")) {
                    if (token.isEmpty()) {
                        continue;
                    }
                    if (blockedHashes.contains(digest(token))) {
                        aborted = true;
                        String rel = root.relativize(file).toString();
                        report.append("LEAK ").append(rel).append(":").append(i + 1)
                                .append(" [redacted]\n");
                    }
                }
            }
        }
        if (!aborted) {
            report.append("CLEAN\n");
        }
        return new RunResult(aborted, report.toString());
    }

    @Test
    @DisplayName("leak aborts before commit and reports file:line without the value")
    void leakAbortsAndRedacts(@TempDir Path root) throws IOException {
        Path src = root.resolve("src");
        Files.createDirectories(src);
        Path offending = src.resolve("Leaky.java");
        Files.write(offending, List.of(
                "class Leaky {",
                "    String ref = \"" + BLOCKED_TOKEN + "\";",
                "}"), StandardCharsets.UTF_8);

        RunResult result = runVerification(root, List.of(digest(BLOCKED_TOKEN)));

        assertTrue(result.aborted, "run must abort before commit when a leak is present");
        assertTrue(result.report.contains("src/Leaky.java:2"),
                "operator must see the offending file and line, got: " + result.report);
        assertFalse(result.report.contains(BLOCKED_TOKEN),
                "blocked value must never be printed, got: " + result.report);
        assertTrue(result.report.contains("[redacted]"), "redaction marker expected");
    }

    @Test
    @DisplayName("clean repository does not abort")
    void cleanRepositoryDoesNotAbort(@TempDir Path root) throws IOException {
        Path src = root.resolve("src");
        Files.createDirectories(src);
        Files.write(src.resolve("Clean.java"), List.of(
                "class Clean {",
                "    String ref = \"ENT-001\";",
                "}"), StandardCharsets.UTF_8);

        RunResult result = runVerification(root, List.of(digest(BLOCKED_TOKEN)));

        assertEquals(false, result.aborted, "clean repository must not abort");
        assertTrue(result.report.contains("CLEAN"));
    }
}
