package com.eneik.factory.guard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Integration tests for registry + audit integration.
 *
 * <p>A fixture branch with a seeded blocked token must produce a BLOCKED
 * outcome; a clean branch must produce ALLOWED. The audit entry must never
 * contain the blocked value.
 */
class LeakGuardServiceTest {

    private static final String SALT = "integration-salt";

    private LeakGuardService serviceWith(String... blocked) {
        EntityLeakGuard tmp = new EntityLeakGuard(SALT, List.of());
        List<String> digests = new java.util.ArrayList<>();
        for (String b : blocked) {
            digests.add(tmp.digest(b));
        }
        return new LeakGuardService(new EntityRegistry.InMemory(SALT, digests));
    }

    @Test
    void seededBlockedTokenBlocksPr() {
        LeakGuardService svc = serviceWith("ENT-007");
        LeakGuardService.AuditEntry entry = svc.evaluate("feature/leaky",
                Map.of("src/Leaky.java", "class Leaky { String x = \"ENT-007\"; }"));
        assertEquals(LeakGuardService.Outcome.BLOCKED, entry.outcome());
        assertEquals(1, entry.locations().size());
        assertTrue(entry.locations().get(0).startsWith("src/Leaky.java:"));
        assertTrue(entry.locations().stream().noneMatch(l -> l.contains("ENT-007")));
    }

    @Test
    void cleanBranchIsAllowed() {
        LeakGuardService svc = serviceWith("ENT-007");
        LeakGuardService.AuditEntry entry = svc.evaluate("feature/clean",
                Map.of("src/Clean.java", "class Clean { int x = 1; }"));
        assertEquals(LeakGuardService.Outcome.ALLOWED, entry.outcome());
        assertTrue(entry.locations().isEmpty());
    }
}
