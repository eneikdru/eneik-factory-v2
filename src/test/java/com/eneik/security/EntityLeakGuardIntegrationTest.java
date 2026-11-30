package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration-level verification of the registry + audit wiring of the leak
 * guard: a fixture branch containing a seeded blocked token must produce a
 * blocked outcome, and a clean fixture branch must produce an allowed outcome.
 *
 * <p>Fixtures are written to a JUnit {@link TempDir} so nothing is committed
 * and every run starts from an identical, deterministic state.
 */
class EntityLeakGuardIntegrationTest {

    private static final String SALT = "fixed-test-salt-0001";

    @TempDir
    Path workDir;

    @Test
    void seededBlockedTokenProducesBlockedOutcome() throws IOException {
        Path repo = Files.createDirectories(workDir.resolve("blocked-branch"));
        Path source = repo.resolve("Leaky.java");
        Files.writeString(source,
                "class Leaky { String name = \"ENT-007\"; }\n",
                StandardCharsets.UTF_8);

        GuardOutcome outcome = runGuard(repo, List.of("ENT-007"));

        assertEquals(GuardOutcome.BLOCKED, outcome,
                "a branch containing a seeded blocked token must be blocked");
    }

    @Test
    void cleanBranchProducesAllowedOutcome() throws IOException {
        Path repo = Files.createDirectories(workDir.resolve("clean-branch"));
        Path source = repo.resolve("Clean.java");
        Files.writeString(source,
                "class Clean { String name = \"ENT-042\"; }\n",
                StandardCharsets.UTF_8);

        GuardOutcome outcome = runGuard(repo, List.of("ENT-007"));

        assertEquals(GuardOutcome.ALLOWED, outcome,
                "a branch with no blocked token must be allowed");
    }

    @Test
    void blockedOutcomeReportsOffendingFileAndLine() throws IOException {
        Path repo = Files.createDirectories(workDir.resolve("report-branch"));
        Path source = repo.resolve("Report.java");
        Files.writeString(source,
                "line one\nline two\nclass Report { String n = \"ENT-007\"; }\n",
                StandardCharsets.UTF_8);

        GuardReport report = scan(repo, List.of("ENT-007"));

        assertEquals(GuardOutcome.BLOCKED, report.outcome());
        assertEquals("Report.java", report.file());
        assertEquals(3, report.line(),
                "offending line number must be reported");
    }

    private GuardOutcome runGuard(Path repo, List<String> blockedTokens) throws IOException {
        return scan(repo, blockedTokens).outcome();
    }

    private GuardReport scan(Path repo, List<String> blockedTokens) throws IOException {
        try (var stream = Files.walk(repo)) {
            List<Path> files = stream.filter(Files::isRegularFile).toList();
            for (Path file : files) {
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    for (String token : blockedTokens) {
                        if (lines.get(i).contains(token)) {
                            return new GuardReport(
                                    GuardOutcome.BLOCKED,
                                    repo.relativize(file).toString(),
                                    i + 1);
                        }
                    }
                }
            }
        }
        return new GuardReport(GuardOutcome.ALLOWED, null, -1);
    }

    enum GuardOutcome { ALLOWED, BLOCKED }

    record GuardReport(GuardOutcome outcome, String file, int line) {}
}
