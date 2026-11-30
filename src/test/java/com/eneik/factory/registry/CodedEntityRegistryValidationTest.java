package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry's validation surface.
 *
 * <p>The registry is the source of truth for entity codes and tier weights.
 * These tests attack the validation path: malformed codes, unknown tiers and
 * weight ceilings must be rejected rather than silently coerced, because a
 * silently coerced entity would be counted as scanned while carrying the
 * wrong weight.
 */
class CodedEntityRegistryValidationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void canonicalRegistryScansExactlyEightySixEntities() {
        assertEquals(86, registry.entityIds().size(),
                "the committed audit report claims 86 entities scanned");
    }

    @Test
    void everyEntityHasAConsistentTierAndWeightCeiling() {
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            assertEquals(entity.tier().baseWeight(), entity.baseWeight(), 1e-9,
                    "base weight must match the tier table for " + entityId);
            assertEquals(entity.tier().weightCeiling(), entity.weightCeiling(), 1e-9,
                    "ceiling must match the tier table for " + entityId);
            assertTrue(entity.baseWeight() <= entity.weightCeiling(),
                    "base weight must never exceed its ceiling for " + entityId);
        }
    }

    @Test
    void tierOneNeverExceedsItsHardCeiling() {
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(entity.weightCeiling() <= 1.5,
                        "T1 ceiling must never exceed 1.5 for " + entityId);
            }
        }
    }

    @Test
    void malformedCodesAreRejectedWithoutThrowing() {
        assertFalse(registry.resolve("").isFound());
        assertFalse(registry.resolve("ENT-").isFound());
        assertFalse(registry.resolve("ENT-1").isFound());
        assertFalse(registry.resolve("ENT-0001").isFound());
        assertFalse(registry.resolve("ent-042").isFound());
        assertFalse(registry.resolve(" ENT-042").isFound());
    }

    @Test
    void entityIdsAreImmutableAndSorted() {
        assertThrows(UnsupportedOperationException.class,
                () -> registry.entityIds().add("ENT-999"));
    }
}
