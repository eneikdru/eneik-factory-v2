package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry (BARCAN-TAG-06).
 *
 * <p>Popper D008: the registry must be proven to reject malformed and
 * out-of-range input, not merely to accept the canonical catalogue. Each test
 * injects a defect and asserts the registry refuses it.
 */
class CodedEntityRegistryFalsificationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void malformedCodedIdsAreRejectedWithoutException() {
        assertFalse(registry.resolve("").isFound());
        assertFalse(registry.resolve("ENT-").isFound());
        assertFalse(registry.resolve("ENT-1").isFound());
        assertFalse(registry.resolve("ENT-0001").isFound());
        assertFalse(registry.resolve("ent-042").isFound());
        assertFalse(registry.resolve("ENT-087").isFound());
        assertFalse(registry.resolve("ENT-000").isFound());
    }

    @Test
    void everyResolvedEntityRespectsItsTierCeiling() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            assertTrue(
                entity.baseWeight() <= entity.weightCeiling(),
                "base weight must not exceed ceiling for " + id);
            assertTrue(
                entity.baseWeight() > 0.0,
                "base weight must be positive for " + id);
        }
    }

    @Test
    void tierCeilingsMatchTheDeclaredHierarchy() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            switch (entity.tier()) {
                case T1 -> assertTrue(entity.weightCeiling() <= 1.5, id + " T1 ceiling");
                case T2 -> assertTrue(entity.weightCeiling() <= 4.0, id + " T2 ceiling");
                case T3 -> assertTrue(entity.weightCeiling() <= 8.0, id + " T3 ceiling");
                default -> throw new AssertionError("unexpected tier for " + id);
            }
        }
    }

    @Test
    void entityIdsAreUniqueAndWellFormed() {
        assertEquals(registry.entityIds().size(), registry.entityIds().stream().distinct().count());
        for (String id : registry.entityIds()) {
            assertTrue(id.matches("ENT-\\d{3}"), "malformed id: " + id);
        }
    }

    @Test
    void resolutionOfNullIsNotFoundNotAnException() {
        assertFalse(registry.resolve(null).isFound());
    }
}
