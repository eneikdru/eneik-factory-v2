package com.eneik.factory.guard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for the pure hashing and matching logic.
 *
 * <p>Popper D008: each test actively tries to falsify the guard, including an
 * injected-token case where a token that is NOT in the registry must not be
 * flagged, and a token that IS in the registry must be flagged.
 */
class EntityLeakGuardTest {

    private static final String SALT = "test-salt";

    private EntityLeakGuard guardWith(String... tokens) {
        EntityLeakGuard g = new EntityLeakGuard(SALT, List.of());
        List<String> digests = new java.util.ArrayList<>();
        for (String t : tokens) {
            digests.add(g.digest(t));
        }
        return new EntityLeakGuard(SALT, digests);
    }

    @Test
    void digestIsDeterministicAndSalted() {
        EntityLeakGuard a = new EntityLeakGuard("salt-a", List.of());
        EntityLeakGuard b = new EntityLeakGuard("salt-b", List.of());
        assertEquals(a.digest("ENT-001"), a.digest("ENT-001"));
        assertFalse(a.digest("ENT-001").equals(b.digest("ENT-001")));
        assertEquals(64, a.digest("ENT-001").length());
    }

    @Test
    void blockedTokenIsDetected() {
        EntityLeakGuard g = guardWith("ENT-042");
        assertTrue(g.isBlocked("ENT-042"));
    }

    @Test
    void injectedTokenIsNotDetected() {
        EntityLeakGuard g = guardWith("ENT-042");
        assertFalse(g.isBlocked("ENT-999"));
        assertFalse(g.isBlocked(""));
        assertFalse(g.isBlocked(null));
    }

    @Test
    void malformedLinesAreHandled() {
        EntityLeakGuard g = guardWith("ENT-042");
        assertFalse(g.lineContainsLeak(null));
        assertFalse(g.lineContainsLeak(""));
        assertFalse(g.lineContainsLeak("   "));
        assertFalse(g.lineContainsLeak("\t\n"));
        assertTrue(g.lineContainsLeak("prefix ENT-042 suffix"));
    }

    @Test
    void scanReportsLocationOnly() {
        EntityLeakGuard g = guardWith("ENT-042");
        List<EntityLeakGuard.LeakFinding> findings =
                g.scan("src/Foo.java", "line one\nENT-042 here\nline three");
        assertEquals(1, findings.size());
        assertEquals("src/Foo.java:2", findings.get(0).toString());
        assertFalse(findings.get(0).toString().contains("ENT-042"));
    }

    @Test
    void exitCodeMapping() {
        assertEquals(EntityLeakGuard.EXIT_CLEAN, EntityLeakGuard.exitCodeFor(List.of()));
        assertEquals(EntityLeakGuard.EXIT_LEAK,
                EntityLeakGuard.exitCodeFor(List.of(new EntityLeakGuard.LeakFinding("a", 1))));
        assertEquals(EntityLeakGuard.EXIT_ERROR, EntityLeakGuard.exitCodeFor(null));
    }

    @Test
    void findingRejectsInvalidLine() {
        assertThrows(IllegalArgumentException.class,
                () -> new EntityLeakGuard.LeakFinding("a", 0));
    }
}
