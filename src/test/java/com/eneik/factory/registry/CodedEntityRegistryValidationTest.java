package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for coded-entity code validation in the registry.
 *
 * <p>The registry must reject free-text identifiers and must never resolve a
 * plaintext blocked name. These tests deliberately feed malformed and blocked
 * inputs and assert the registry refuses them rather than silently accepting.
 */
class CodedEntityRegistryValidationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void rejectsFreeTextIdentifier() {
        assertFalse(registry.resolve("Zephyrion Quasar").isFound());
        assertFalse(registry.resolve("ENT-42").isFound());
        assertFalse(registry.resolve("ENT-0042").isFound());
        assertFalse(registry.resolve("ent-042").isFound());
    }

    @Test
    void rejectsEmptyAndWhitespaceIdentifiers() {
        assertFalse(registry.resolve("").isFound());
        assertFalse(registry.resolve("   ").isFound());
        assertFalse(registry.resolve("\t").isFound());
    }

    @Test
    void rejectsOutOfRangeCodedIdentifiers() {
        assertFalse(registry.resolve("ENT-000").isFound());
        assertFalse(registry.resolve("ENT-087").isFound());
        assertFalse(registry.resolve("ENT-999").isFound());
    }

    @Test
    void everyResolvedEntityHasConsistentTierCeiling() {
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
                default -> throw new IllegalStateException("unexpected tier for " + id);
            }
        }
    }

    @Test
    void resolutionIsDeterministicAcrossRepeatedCalls() {
        EntityResolution first = registry.resolve("ENT-001");
        EntityResolution second = registry.resolve("ENT-001");
        assertEquals(first, second);
    }
}
