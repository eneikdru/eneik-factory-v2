package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the registry's code validation (BARCAN-TAG-06).
 *
 * <p>The registry must reject malformed codes rather than silently accept
 * them, and must never echo a rejected plaintext name back to the caller.
 */
class CodedEntityRegistryValidationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void malformedCodesAreRejectedWithoutException() {
        assertFalse(registry.resolve("").isFound());
        assertFalse(registry.resolve("ENT-1").isFound());
        assertFalse(registry.resolve("ENT-0001").isFound());
        assertFalse(registry.resolve("ent-001").isFound());
        assertFalse(registry.resolve("ENT-087").isFound());
    }

    @Test
    void everyCanonicalCodeResolvesToAValidTier() {
        for (String code : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(code);
            assertTrue(resolution.isFound(), "canonical code must resolve: " + code);
            CodedEntity entity = resolution.entity().orElseThrow();
            assertEquals(code, entity.entityId());
            assertTrue(entity.baseWeight() > 0.0d);
            assertTrue(entity.weightCeiling() >= entity.baseWeight());
        }
    }

    @Test
    void t1EntitiesNeverExceedHardCeiling() {
        for (String code : registry.entityIds()) {
            CodedEntity entity = registry.resolve(code).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(entity.weightCeiling() <= 1.5d,
                        "T1 ceiling must never exceed 1.5 for " + code);
            }
        }
    }
}
