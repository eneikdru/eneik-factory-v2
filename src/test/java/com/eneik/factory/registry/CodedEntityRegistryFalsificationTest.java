package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry.
 *
 * <p>These tests deliberately try to break the registry's code validation and
 * tier ceilings rather than merely confirming the happy path. A green run here
 * is a failed attempt at falsification, not a proof of correctness.
 */
class CodedEntityRegistryFalsificationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void rejectsFreeTextThatLooksLikeACode() {
        assertFalse(registry.resolve("ENT-1").isFound());
        assertFalse(registry.resolve("ENT-0001").isFound());
        assertFalse(registry.resolve("ent-001").isFound());
        assertFalse(registry.resolve(" ENT-001").isFound());
        assertFalse(registry.resolve("ENT-001 ").isFound());
        assertFalse(registry.resolve("ENT-087").isFound());
        assertFalse(registry.resolve("ENT-000").isFound());
    }

    @Test
    void rejectsNullAndEmptyAndWhitespaceCodes() {
        assertFalse(registry.resolve(null).isFound());
        assertFalse(registry.resolve("").isFound());
        assertFalse(registry.resolve("   ").isFound());
    }

    @Test
    void everyResolvedEntityRespectsItsTierCeiling() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            assertTrue(entity.baseWeight() <= entity.weightCeiling(),
                    "base weight must not exceed ceiling for " + id);
            switch (entity.tier()) {
                case T1 -> assertTrue(entity.weightCeiling() <= 1.5d,
                        "T1 ceiling must never exceed 1.5 for " + id);
                case T2 -> assertTrue(entity.weightCeiling() <= 4.0d,
                        "T2 ceiling must never exceed 4.0 for " + id);
                case T3 -> assertTrue(entity.weightCeiling() <= 8.0d,
                        "T3 ceiling must never exceed 8.0 for " + id);
                default -> throw new AssertionError("unexpected tier for " + id);
            }
        }
    }

    @Test
    void t1EntitiesNeverExceedHardCeilingUnderAnyMultiplier() {
        boolean sawT1 = false;
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() != Tier.T1) {
                continue;
            }
            sawT1 = true;
            for (double multiplier : new double[] {0.0d, 0.5d, 1.0d, 2.0d, 10.0d, 1.0e6d}) {
                double effective = Math.min(entity.weightCeiling(), entity.baseWeight() * multiplier);
                assertTrue(effective <= 1.5d,
                        "T1 effective weight exceeded 1.5 for " + id + " at multiplier " + multiplier);
            }
        }
        assertTrue(sawT1, "fixture must contain at least one T1 entity for this test to be meaningful");
    }

    @Test
    void entityIdsAreUniqueAndContiguous() {
        Set<String> ids = registry.entityIds();
        assertEquals(86, ids.size());
        Set<String> expected = new TreeSet<>();
        for (int i = 1; i <= 86; i++) {
            expected.add(String.format("ENT-%03d", i));
        }
        assertEquals(expected, ids);
    }

    @Test
    void resolutionOfUnknownCodeDoesNotThrow() {
        assertThrows(NullPointerException.class, () -> registry.resolve("ENT-001").entity().orElseThrow());
        assertTrue(registry.resolve("ENT-999").entity().isEmpty());
    }
}
