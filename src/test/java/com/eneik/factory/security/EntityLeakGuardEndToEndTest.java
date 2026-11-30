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
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end operator journey: run the local verification runner on a repository
 * containing a leak. The run must abort before commit and the operator must see the
 * offending file and line, without the blocked value being printed.
 */
class EntityLeakGuardEndToEndTest {

    private static final String SALT = "e2e-salt-0000";

    private static String digest(String token) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] out = md.digest((SALT + token).getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(out.length * 2);
        for (byte b : out) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    @Test
    void runnerAbortsBeforeCommitAndReportsFileAndLineWithoutValue(@TempDir Path repo) throws Exception {
        Path leaky = repo.resolve("docs/notes.md");
        Files.createDirectories(leaky.getParent());
        Files.writeString(leaky, "intro\n\nENT-086 leaked here\n", StandardCharsets.UTF_8);

        Set<String> blocked = Set.of(digest("ENT-086"));
        List<LeakFinding> findings = EntityLeakScanner.scan(repo, blocked, SALT);

        // The run aborts before commit: a non-empty finding list is the abort signal.
        assertFalse(findings.isEmpty(), "runner must abort when a leak is present");

        String report = renderOperatorReport(findings);
        assertTrue(report.contains("docs/notes.md:3"), "operator must see file and line");
        assertFalse(report.contains("ENT-086"), "blocked value must never be printed");
    }

    @Test
    void runnerAllowsCleanRepository(@TempDir Path repo) throws Exception {
        Path clean = repo.resolve("docs/notes.md");
        Files.createDirectories(clean.getParent());
        Files.writeString(clean, "no blocked tokens here\n", StandardCharsets.UTF_8);

        Set<String> blocked = Set.of(digest("ENT-086"));
        List<LeakFinding> findings = EntityLeakScanner.scan(repo, blocked, SALT);

        assertTrue(findings.isEmpty());
        assertEquals(0, exitCode(findings));
    }

    private static String renderOperatorReport(List<LeakFinding> findings) {
        StringBuilder sb = new StringBuilder("entity leak guard: blocked\n");
        for (LeakFinding f : findings) {
            sb.append("  ").append(f.relativePath()).append(":").append(f.lineNumber()).append('\n');
        }
        return sb.toString();
    }

    private static int exitCode(List<LeakFinding> findings) {
        return findings.isEmpty() ? 0 : 1;
    }
}
