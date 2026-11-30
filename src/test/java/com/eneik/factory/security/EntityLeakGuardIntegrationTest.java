package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration coverage for the registry + audit wiring of the entity leak guard.
 *
 * <p>Acceptance criterion: a fixture branch with a seeded blocked token produces a
 * blocked outcome, and a clean branch produces an allowed one. The salt is fixed so
 * the test is deterministic (no wall-clock, no random source).
 */
class EntityLeakGuardIntegrationTest {

    private static final String SALT = "integration-salt-0000";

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
    void seededBlockedTokenProducesBlockedOutcome(@TempDir Path repo) throws Exception {
        Path file = repo.resolve("src/leaky.txt");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "line one\nENT-042 appears here\n", StandardCharsets.UTF_8);

        Set<String> blocked = Set.of(digest("ENT-042"));
        List<LeakFinding> findings = EntityLeakScanner.scan(repo, blocked, SALT);

        assertEquals(1, findings.size(), "exactly one finding expected");
        LeakFinding f = findings.get(0);
        assertEquals("src/leaky.txt", f.relativePath());
        assertEquals(2, f.lineNumber());
        assertFalse(f.toString().contains("ENT-042"), "blocked value must never be rendered");
    }

    @Test
    void cleanBranchProducesAllowedOutcome(@TempDir Path repo) throws Exception {
        Path file = repo.resolve("src/clean.txt");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "ENT-001 is a coded entity, not a blocked token\n", StandardCharsets.UTF_8);

        Set<String> blocked = Set.of(digest("ENT-042"));
        List<LeakFinding> findings = EntityLeakScanner.scan(repo, blocked, SALT);

        assertTrue(findings.isEmpty(), "clean branch must produce no findings");
    }
}
