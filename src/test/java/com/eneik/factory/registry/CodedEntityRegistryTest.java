package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry: the registry must resolve
 * only well-formed coded identifiers and must never expose a real name.
 */
class CodedEntityRegistryTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void resolvesEveryCodedEntity() {
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, registry.entityIds().size());
        for (String id : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "coded id must resolve: " + id);
            assertEquals(id, resolution.entity().orElseThrow().entityId());
        }
    }

    @Test
    void rejectsMalformedCodes() {
        assertFalse(registry.resolve("ENT-1").isFound());
        assertFalse(registry.resolve("ENT-0001").isFound());
        assertFalse(registry.resolve("ent-001").isFound());
        assertFalse(registry.resolve("Some Real Name").isFound());
        assertFalse(registry.resolve(null).isFound());
    }

    @Test
    void tierCeilingsAreEnforcedByConstruction() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            assertTrue(entity.baseWeight() <= entity.weightCeiling(),
                    "base weight must not exceed ceiling for " + id);
            if (entity.tier() == Tier.T1) {
                assertTrue(entity.weightCeiling() <= 1.5,
                        "T1 ceiling must never exceed 1.5 for " + id);
            }
        }
    }
}
