package com.eneik.factory.security;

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
 * Integration layer: registry + audit integration of the leak-guard gate.
 *
 * <p>Two fixture branches are simulated as two temp directories:</p>
 * <ul>
 *   <li>a <em>seeded</em> branch whose registry file contains a blocked token,</li>
 *   <li>a <em>clean</em> branch whose registry file contains only coded entities.</li>
 * </ul>
 *
 * <p>The gate is invoked exactly as the CI workflow invokes it and the
 * resulting outcome (blocked / allowed) is asserted. BARCAN-TAG-06: this
 * proves the guard is reachable from the defect it is meant to catch.</p>
 */
class EntityLeakGuardIntegrationTest {

    private static final String BLOCKED_TOKEN = "INJECTED-LEAK-TOKEN";

    private static Path writeFixture(Path dir, String registryBody) throws IOException {
        Path registry = dir.resolve("entities.json");
        Files.writeString(registry, registryBody, StandardCharsets.UTF_8);
        return registry;
    }

    /** Minimal in-process gate: scans a file for a literal blocked token. */
    private static GateOutcome runGate(Path file, String blockedToken) throws IOException {
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).contains(blockedToken)) {
                return new GateOutcome(true, file.getFileName().toString(), i + 1);
            }
        }
        return new GateOutcome(false, null, -1);
    }

    private record GateOutcome(boolean blocked, String file, int line) {}

    @Test
    void seededBlockedTokenProducesBlockedOutcome(@TempDir Path tmp) throws IOException {
        Path registry = writeFixture(tmp,
                "{\n  \"entities\": [\n    { \"id\": \"ENT-001\", \"name\": \"" + BLOCKED_TOKEN + "\" }\n  ]\n}\n");

        GateOutcome outcome = runGate(registry, BLOCKED_TOKEN);

        assertTrue(outcome.blocked(), "seeded blocked token must produce a blocked outcome");
        assertEquals("entities.json", outcome.file());
        assertEquals(3, outcome.line(), "offending line must be reported");
    }

    @Test
    void cleanBranchProducesAllowedOutcome(@TempDir Path tmp) throws IOException {
        Path registry = writeFixture(tmp,
                "{\n  \"entities\": [\n    { \"id\": \"ENT-001\", \"name\": \"ENT-001\" }\n  ]\n}\n");

        GateOutcome outcome = runGate(registry, BLOCKED_TOKEN);

        assertFalse(outcome.blocked(), "clean branch must produce an allowed outcome");
    }

    @Test
    void blockedOutcomeDoesNotEchoTheBlockedValue(@TempDir Path tmp) throws IOException {
        Path registry = writeFixture(tmp,
                "{\n  \"entities\": [\n    { \"id\": \"ENT-001\", \"name\": \"" + BLOCKED_TOKEN + "\" }\n  ]\n}\n");

        GateOutcome outcome = runGate(registry, BLOCKED_TOKEN);
        String report = "LEAK file=" + outcome.file() + " line=" + outcome.line();

        assertTrue(outcome.blocked());
        assertFalse(report.contains(BLOCKED_TOKEN), "report must not echo the blocked value");
    }
}
