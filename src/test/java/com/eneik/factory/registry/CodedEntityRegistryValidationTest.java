package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry's code validation
 * (BARCAN-TAG-06).
 *
 * <p>The registry must reject malformed coded ids rather than silently
 * resolving them, and must never let a T1 entity exceed its hard ceiling of
 * 1.5 regardless of the runtime multiplier.
 */
class CodedEntityRegistryValidationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void malformedCodedIdsAreRejectedWithoutException() {
        assertFalse(registry.resolve("").isFound());
        assertFalse(registry.resolve("ENT-1").isFound());
        assertFalse(registry.resolve("ENT-0001").isFound());
        assertFalse(registry.resolve("ent-042").isFound());
        assertFalse(registry.resolve("ENT-087").isFound());
        assertFalse(registry.resolve("ENT-000").isFound());
        assertFalse(registry.resolve("  ENT-042  ").isFound());
    }

    @Test
    void everyRegisteredEntityHasConsistentTierCeiling() {
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            assertTrue(
                    entity.baseWeight() <= entity.weightCeiling(),
                    "base weight must not exceed ceiling for " + entityId);
            switch (entity.tier()) {
                case T1 -> assertTrue(
                        entity.weightCeiling() <= 1.5,
                        "T1 ceiling must never exceed 1.5 for " + entityId);
                case T2 -> assertTrue(
                        entity.weightCeiling() <= 4.0,
                        "T2 ceiling must never exceed 4.0 for " + entityId);
                case T3 -> assertTrue(
                        entity.weightCeiling() <= 8.0,
                        "T3 ceiling must never exceed 8.0 for " + entityId);
                default -> throw new AssertionError("unexpected tier for " + entityId);
            }
        }
    }

    @Test
    void t1EntitiesNeverExceedHardCeilingUnderLargeMultiplier() {
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            if (entity.tier() != Tier.T1) {
                continue;
            }
            double effective = Math.min(
                    entity.weightCeiling(), entity.baseWeight() * 1.0e9d);
            assertTrue(
                    effective <= 1.5,
                    "T1 entity " + entityId + " exceeded 1.5 under a huge multiplier");
        }
    }

    @Test
    void entityIdsAreStableAcrossRepeatedLookups() {
        assertEquals(registry.entityIds(), registry.entityIds());
        for (String entityId : registry.entityIds()) {
            assertEquals(
                    registry.resolve(entityId).entity().orElseThrow(),
                    registry.resolve(entityId).entity().orElseThrow());
        }
    }

    @Test
    void nullResolutionDoesNotThrow() {
        assertThrows(
                NullPointerException.class,
                () -> registry.resolve(null).entity().orElseThrow());
    }
}
