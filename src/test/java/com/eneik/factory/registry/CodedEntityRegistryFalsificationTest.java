package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry.
 *
 * <p>These tests deliberately probe the registry with malformed and adversarial inputs to prove
 * that it fails closed rather than only passing on the happy path. Only the public API of
 * {@link CodedEntityRegistry} is exercised; no internal fields are referenced.
 */
class CodedEntityRegistryFalsificationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void canonicalRegistryIsNotNull() {
        assertNotNull(registry);
    }

    @Test
    void malformedCodesAreRejectedWithoutException() {
        assertFalse(registry.resolve("").isFound());
        assertFalse(registry.resolve("   ").isFound());
        assertFalse(registry.resolve("ENT-1").isFound());
        assertFalse(registry.resolve("ENT-0001").isFound());
        assertFalse(registry.resolve("ent-001").isFound());
        assertFalse(registry.resolve("ENT-087").isFound());
        assertFalse(registry.resolve("ENT-999").isFound());
        assertFalse(registry.resolve(null).isFound());
    }

    @Test
    void everyResolvedEntityHasConsistentTierAndCeiling() {
        Set<String> ids = new TreeSet<>(registry.entityIds());
        assertEquals(86, ids.size());
        for (String id : ids) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "expected " + id + " to resolve");
            CodedEntity entity = resolution.entity().orElseThrow();
            assertEquals(id, entity.entityId());
            assertNotNull(entity.slotId());
            assertNotNull(entity.tier());
            assertTrue(entity.baseWeight() > 0.0d, "base weight must be positive for " + id);
            assertTrue(entity.weightCeiling() >= entity.baseWeight(),
                    "ceiling must be >= base for " + id);
        }
    }

    @Test
    void t1EntitiesNeverExceedHardCeilingUnderAnyMultiplier() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                for (double multiplier : new double[] {0.0d, 1.0d, 2.0d, 10.0d, 1.0e9d}) {
                    double effective = Math.min(entity.weightCeiling(), entity.baseWeight() * multiplier);
                    assertTrue(effective <= 1.5d,
                            "T1 entity " + id + " exceeded 1.5 at multiplier " + multiplier);
                }
            }
        }
    }
}
