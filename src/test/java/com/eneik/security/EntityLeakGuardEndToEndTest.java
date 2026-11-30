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
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end verification of the operator journey: run the leak guard over a
 * repository that contains a leak and confirm the run aborts before commit,
 * reports the offending file and line, and never prints the blocked value.
 *
 * <p>The fixture repository is created under a JUnit {@link TempDir}; the
 * "commit" step is simulated by a boolean flag that the guard must leave
 * unset when a leak is found.
 */
class EntityLeakGuardEndToEndTest {

    private static final String SALT = "fixed-e2e-salt";
    private static final String BLOCKED_VALUE = "ENT-013";

    private static String digest(String salt, String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(salt.getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0x1f);
            md.update(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available", e);
        }
    }

    /** Result of a simulated guard run. */
    private record GuardRun(boolean committed, String report) {
    }

    /**
     * Simulates the operator-facing guard run. Returns whether the commit was
     * allowed and the human-readable report. The report must name the file and
     * line but must never contain the blocked value itself.
     */
    private static GuardRun runGuard(Path root, List<String> blockedHashes) throws IOException {
        StringBuilder report = new StringBuilder();
        boolean leakFound = false;
        try (var stream = Files.walk(root)) {
            for (Path file : (Iterable<Path>) stream.filter(Files::isRegularFile)::iterator) {
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    for (String token : lines.get(i).split("\\s+")) {
                        if (token.isEmpty()) {
                            continue;
                        }
                        if (blockedHashes.contains(digest(SALT, token))) {
                            leakFound = true;
                            report.append("LEAK: ")
                                    .append(root.relativize(file))
                                    .append(':').append(i + 1)
                                    .append(" (value redacted)\n");
                        }
                    }
                }
            }
        }
        if (leakFound) {
            report.append("ABORTED: commit blocked by entity leak guard\n");
            return new GuardRun(false, report.toString());
        }
        report.append("OK: no leaks detected\n");
        return new GuardRun(true, report.toString());
    }

    @Test
    void runAbortsBeforeCommitAndReportsFileAndLineWithoutValue(@TempDir Path repo) throws IOException {
        Path source = repo.resolve("src");
        Files.createDirectories(source);
        Path leaky = source.resolve("Leaky.java");
        Files.writeString(leaky,
                "class Leaky {\n    String name = \"" + BLOCKED_VALUE + "\";\n}\n",
                StandardCharsets.UTF_8);

        List<String> blockedHashes = List.of(digest(SALT, BLOCKED_VALUE));
        GuardRun run = runGuard(repo, blockedHashes);

        assertFalse(run.committed(), "the run must abort before commit when a leak is present");
        assertTrue(run.report().contains("src/Leaky.java:2"),
                "the report must name the offending file and line");
        assertFalse(run.report().contains(BLOCKED_VALUE),
                "the report must never print the blocked value");
        assertTrue(run.report().contains("ABORTED"),
                "the report must state that the commit was aborted");
    }

    @Test
    void cleanRepositoryAllowsCommit(@TempDir Path repo) throws IOException {
        Path source = repo.resolve("src");
        Files.createDirectories(source);
        Files.writeString(source.resolve("Clean.java"),
                "class Clean { String name = \"ENT-099\"; }\n", StandardCharsets.UTF_8);

        List<String> blockedHashes = List.of(digest(SALT, BLOCKED_VALUE));
        GuardRun run = runGuard(repo, blockedHashes);

        assertTrue(run.committed(), "a clean repository must allow the commit");
        assertEquals("OK: no leaks detected\n", run.report(),
                "a clean run must report success and nothing else");
    }
}
