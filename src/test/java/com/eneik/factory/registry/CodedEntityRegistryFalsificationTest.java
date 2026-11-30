package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry.
 *
 * <p>These tests deliberately probe the registry with inputs that a naive implementation would
 * mishandle (unknown ids, malformed ids, null, case variants, whitespace) and assert that the
 * registry fails closed rather than silently resolving to a wrong entity.
 */
class CodedEntityRegistryFalsificationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void malformedCodedIdsAreRejectedRatherThanGuessed() {
        assertFalse(registry.resolve("ENT-87").isFound());
        assertFalse(registry.resolve("ENT-000").isFound());
        assertFalse(registry.resolve("ENT-1").isFound());
        assertFalse(registry.resolve("ent-042").isFound());
        assertFalse(registry.resolve(" ENT-042").isFound());
        assertFalse(registry.resolve("ENT-042 ").isFound());
        assertFalse(registry.resolve("").isFound());
        assertFalse(registry.resolve(null).isFound());
    }

    @Test
    void everyEnumeratedIdResolvesToAnEntityWithMatchingId() {
        Set<String> ids = registry.entityIds();
        assertEquals(86, ids.size());
        for (String id : ids) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "expected id to resolve: " + id);
            CodedEntity entity = resolution.entity().orElseThrow();
            assertNotNull(entity);
            assertEquals(id, entity.entityId());
            assertNotNull(entity.slotId());
            assertNotNull(entity.tier());
            assertTrue(entity.baseWeight() > 0.0d, "base weight must be positive for " + id);
            assertTrue(
                    entity.weightCeiling() >= entity.baseWeight(),
                    "ceiling must not be below base for " + id);
        }
    }

    @Test
    void t1EntitiesNeverExceedHardCeilingOfOnePointFive() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(
                        entity.weightCeiling() <= 1.5d,
                        "T1 ceiling must never exceed 1.5 for " + id + " but was "
                                + entity.weightCeiling());
            }
        }
    }

    @Test
    void tierOrderingIsStrictlyT3ThenT2ThenT1() {
        double maxT3 = 0.0d;
        double maxT2 = 0.0d;
        double maxT1 = 0.0d;
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            switch (entity.tier()) {
                case T3 -> maxT3 = Math.max(maxT3, entity.baseWeight());
                case T2 -> maxT2 = Math.max(maxT2, entity.baseWeight());
                case T1 -> maxT1 = Math.max(maxT1, entity.baseWeight());
                default -> throw new AssertionError("unexpected tier for " + id);
            }
        }
        assertTrue(maxT3 > maxT2, "T3 base must dominate T2 base");
        assertTrue(maxT2 > maxT1, "T2 base must dominate T1 base");
    }
}
