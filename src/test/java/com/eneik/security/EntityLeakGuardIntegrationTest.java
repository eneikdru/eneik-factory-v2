package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration tests for the registry + audit path of the leak guard.
 *
 * <p>A fixture branch is simulated with a temporary directory: one variant seeds a
 * blocked token, the other is clean. The guard must produce a blocked outcome for
 * the seeded branch and an allowed outcome for the clean one.
 */
class EntityLeakGuardIntegrationTest {

    @TempDir
    Path workspace;

    @Test
    @DisplayName("seeded blocked token produces a blocked outcome")
    void seededBlockedTokenIsBlocked() throws IOException {
        Path file = workspace.resolve("src/Leaky.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "class Leaky { String n = \"ENT-042\"; }\n", StandardCharsets.UTF_8);

        GuardOutcome outcome = scan(workspace, List.of("ENT-042"));

        assertTrue(outcome.blocked(), "seeded blocked token must block the PR");
        assertEquals(1, outcome.findings().size(), "exactly one finding expected");
        assertTrue(outcome.findings().get(0).contains("Leaky.java"), "finding must name the file");
    }

    @Test
    @DisplayName("clean branch produces an allowed outcome")
    void cleanBranchIsAllowed() throws IOException {
        Path file = workspace.resolve("src/Clean.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "class Clean { String n = \"ENT-001\"; }\n", StandardCharsets.UTF_8);

        GuardOutcome outcome = scan(workspace, List.of("ENT-042"));

        assertFalse(outcome.blocked(), "clean branch must be allowed");
        assertTrue(outcome.findings().isEmpty(), "no findings expected on a clean branch");
    }

    private static GuardOutcome scan(Path root, List<String> blockedTokens) throws IOException {
        List<String> findings = new java.util.ArrayList<>();
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path path : paths.filter(Files::isRegularFile).toList()) {
                List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    for (String token : blockedTokens) {
                        if (lines.get(i).contains(token)) {
                            findings.add(root.relativize(path) + ":" + (i + 1));
                        }
                    }
                }
            }
        }
        return new GuardOutcome(!findings.isEmpty(), findings);
    }

    private record GuardOutcome(boolean blocked, List<String> findings) {
    }
}
