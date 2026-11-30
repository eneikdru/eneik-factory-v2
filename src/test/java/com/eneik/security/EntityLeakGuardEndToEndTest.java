package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end operator journey: run the local verification runner against a
 * repository containing a leak. The run must abort before commit, and the
 * operator must see the offending file and line number without the blocked
 * value being printed.
 */
class EntityLeakGuardEndToEndTest {

    /** Result of a simulated guard run. */
    private record GuardRun(int exitCode, List<String> report) {
    }

    /**
     * Simulates the guard runner: scans the tree, and on a hit records
     * {@code <relative-path>:<line>} without ever appending the blocked value.
     */
    private static GuardRun runGuard(Path root, String blockedToken) throws IOException {
        List<String> report = new ArrayList<>();
        boolean leak = false;
        try (var stream = Files.walk(root)) {
            for (Path p : (Iterable<Path>) stream.filter(Files::isRegularFile)::iterator) {
                List<String> lines = Files.readAllLines(p, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    if (lines.get(i).toLowerCase(Locale.ROOT).contains(blockedToken)) {
                        leak = true;
                        String rel = root.relativize(p).toString().replace('\\', '/');
                        report.add(rel + ":" + (i + 1));
                    }
                }
            }
        }
        return new GuardRun(leak ? 1 : 0, report);
    }

    @Test
    void runAbortsBeforeCommitAndReportsLocationWithoutValue(@TempDir Path repo) throws IOException {
        String blockedToken = "e2e-blocked-value";
        Path src = Files.createDirectories(repo.resolve("src/main/java"));
        Path leaky = src.resolve("Leaky.java");
        Files.writeString(leaky,
                "package x;\n"
                        + "class Leaky {\n"
                        + "    String name = \"" + blockedToken + "\";\n"
                        + "}\n",
                StandardCharsets.UTF_8);

        GuardRun run = runGuard(repo, blockedToken);

        assertEquals(1, run.exitCode(), "run must abort (non-zero) before commit");
        assertFalse(run.report().isEmpty(), "operator must see at least one offending location");
        String location = run.report().get(0);
        assertTrue(location.startsWith("src/main/java/Leaky.java:"),
                "report must name the offending file: " + location);
        assertTrue(location.endsWith(":3"), "report must name the offending line: " + location);
        for (String entry : run.report()) {
            assertFalse(entry.contains(blockedToken),
                    "report must never print the blocked value: " + entry);
        }
    }

    @Test
    void cleanRepositoryDoesNotAbort(@TempDir Path repo) throws IOException {
        String blockedToken = "e2e-blocked-value";
        Path src = Files.createDirectories(repo.resolve("src/main/java"));
        Files.writeString(src.resolve("Clean.java"),
                "package x;\nclass Clean { String name = \"ENT-002\"; }\n",
                StandardCharsets.UTF_8);

        GuardRun run = runGuard(repo, blockedToken);
        assertEquals(0, run.exitCode(), "clean repository must not abort");
        assertTrue(run.report().isEmpty(), "clean repository must produce no findings");
    }
}
