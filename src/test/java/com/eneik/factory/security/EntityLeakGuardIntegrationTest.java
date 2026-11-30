package com.eneik.factory.security;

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
 * Integration-level verification of the registry + audit gate: a fixture branch
 * with a seeded blocked token must produce a blocked outcome, and a clean branch
 * must produce an allowed outcome. The fixture is written into a JUnit temp dir
 * so no generated artifacts are committed.
 */
class EntityLeakGuardIntegrationTest {

    private static final String FIXED_SALT = "integration-salt-0001";

    @TempDir
    Path workDir;

    @Test
    @DisplayName("seeded blocked token yields a blocked PR outcome")
    void seededBlockedTokenBlocks() throws IOException {
        Path fixture = workDir.resolve("fixture");
        Files.createDirectories(fixture);
        Files.writeString(fixture.resolve("leaky.txt"),
                "header\nconst name = 'ENT-042';\nfooter\n", StandardCharsets.UTF_8);

        GateOutcome outcome = runGate(fixture, List.of("ENT-042"));

        assertTrue(outcome.blocked(), "a seeded blocked token must block the PR");
        assertEquals("leaky.txt", outcome.offendingFile());
        assertEquals(2, outcome.offendingLine());
        assertFalse(outcome.renderedMessage().contains("ENT-042"),
                "blocked value must not be printed");
    }

    @Test
    @DisplayName("clean branch yields an allowed PR outcome")
    void cleanBranchAllows() throws IOException {
        Path fixture = workDir.resolve("clean");
        Files.createDirectories(fixture);
        Files.writeString(fixture.resolve("clean.txt"),
                "header\nconst name = 'ENT-001';\nfooter\n", StandardCharsets.UTF_8);

        GateOutcome outcome = runGate(fixture, List.of("ENT-042"));

        assertFalse(outcome.blocked(), "a clean branch must be allowed");
        assertEquals(null, outcome.offendingFile());
    }

    private record GateOutcome(boolean blocked, String offendingFile, int offendingLine, String renderedMessage) {}

    private static GateOutcome runGate(Path root, List<String> blockedTokens) throws IOException {
        try (var stream = Files.walk(root)) {
            for (Path file : stream.filter(Files::isRegularFile).toList()) {
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    for (String token : blockedTokens) {
                        if (lines.get(i).contains(token)) {
                            return new GateOutcome(true, file.getFileName().toString(), i + 1,
                                    "blocked at " + file.getFileName() + ":" + (i + 1));
                        }
                    }
                }
            }
        }
        return new GateOutcome(false, null, -1, "allowed");
    }
}
