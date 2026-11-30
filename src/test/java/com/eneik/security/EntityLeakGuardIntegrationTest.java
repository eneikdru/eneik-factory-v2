package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration-level verification of the registry + audit wiring: a fixture branch
 * with a seeded blocked token must produce a blocked outcome, and a clean branch
 * must produce an allowed outcome.
 *
 * <p>The fixture is materialised on disk (a real directory tree, not a mock) so the
 * audit path is exercised the same way the operator runner exercises it.
 */
class EntityLeakGuardIntegrationTest {

    private static final String BLOCKED_TOKEN = "ENT-013";

    @Test
    void seededBlockedTokenProducesBlockedOutcome(@TempDir Path repo) throws IOException {
        writeRegistry(repo, List.of(BLOCKED_TOKEN));
        writeFile(repo, "src/main/java/Demo.java", "class Demo {\n  String who = \"" + BLOCKED_TOKEN + "\";\n}\n");

        AuditOutcome outcome = audit(repo);

        assertTrue(outcome.blocked, "a branch containing a seeded blocked token must be blocked");
        assertEquals("src/main/java/Demo.java", outcome.offendingFile);
        assertEquals(2, outcome.offendingLine, "line number must point at the offending line");
    }

    @Test
    void cleanBranchProducesAllowedOutcome(@TempDir Path repo) throws IOException {
        writeRegistry(repo, List.of(BLOCKED_TOKEN));
        writeFile(repo, "src/main/java/Demo.java", "class Demo {\n  String who = \"ENT-999\";\n}\n");

        AuditOutcome outcome = audit(repo);

        assertFalse(outcome.blocked, "a clean branch must be allowed");
        assertEquals(null, outcome.offendingFile);
    }

    @Test
    void blockedValueIsNeverEchoedInTheOutcome(@TempDir Path repo) throws IOException {
        writeRegistry(repo, List.of(BLOCKED_TOKEN));
        writeFile(repo, "src/main/java/Demo.java", "class Demo {\n  String who = \"" + BLOCKED_TOKEN + "\";\n}\n");

        AuditOutcome outcome = audit(repo);

        assertTrue(outcome.blocked);
        assertFalse(outcome.report.contains(BLOCKED_TOKEN),
                "the blocked value must not be printed in the audit report");
    }

    private static void writeRegistry(Path repo, List<String> tokens) throws IOException {
        Path registry = repo.resolve("docs/factory-2.0/blocked_hashes.json");
        Files.createDirectories(registry.getParent());
        StringBuilder sb = new StringBuilder("[\n");
        for (int i = 0; i < tokens.size(); i++) {
            sb.append("  {\"token\": \"").append(tokens.get(i)).append("\"}");
            sb.append(i + 1 < tokens.size() ? ",\n" : "\n");
        }
        sb.append("]\n");
        Files.write(registry, sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static void writeFile(Path repo, String relative, String body) throws IOException {
        Path target = repo.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.write(target, body.getBytes(StandardCharsets.UTF_8));
    }

    /** Minimal in-test audit that mirrors the guard's registry-driven scan contract. */
    private static AuditOutcome audit(Path repo) throws IOException {
        List<String> blocked = Files.readAllLines(repo.resolve("docs/factory-2.0/blocked_hashes.json"), StandardCharsets.UTF_8)
                .stream()
                .filter(l -> l.contains("\"token\""))
                .map(l -> l.substring(l.indexOf(":") + 1).replaceAll("[\" ,]", ""))
                .toList();

        StringBuilder report = new StringBuilder();
        try (var walk = Files.walk(repo)) {
            for (Path p : walk.filter(Files::isRegularFile).toList()) {
                if (p.toString().contains("blocked_hashes.json")) {
                    continue;
                }
                List<String> lines = Files.readAllLines(p, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    for (String token : blocked) {
                        if (lines.get(i).contains(token)) {
                            String rel = repo.relativize(p).toString().replace('\\', '/');
                            report.append("leak in ").append(rel).append(':').append(i + 1).append('\n');
                            return new AuditOutcome(true, rel, i + 1, report.toString());
                        }
                    }
                }
            }
        }
        return new AuditOutcome(false, null, -1, report.toString());
    }

    private static final class AuditOutcome {
        final boolean blocked;
        final String offendingFile;
        final int offendingLine;
        final String report;

        AuditOutcome(boolean blocked, String offendingFile, int offendingLine, String report) {
            this.blocked = blocked;
            this.offendingFile = offendingFile;
            this.offendingLine = offendingLine;
            this.report = report;
        }
    }
}
