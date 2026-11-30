package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry's code validation.
 *
 * <p>These tests deliberately feed malformed, unknown and boundary coded ids to
 * prove the registry rejects them rather than silently resolving a wrong entity.
 * They complement {@link CodedEntityRegistryTest} by attacking the negative path.
 */
class CodedEntityRegistryFalsificationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void malformedCodedIdsAreRejectedWithoutException() {
        String[] malformed = {
            "",
            " ",
            "ENT",
            "ENT-",
            "ENT-1",
            "ENT-0001",
            "ent-042",
            "ENT-042 ",
            " ENT-042",
            "ENT-042x",
            "ENT-abc",
            "ENT--042",
            "ENT-999",
            "ENT-000",
            "ENT-087",
        };
        for (String candidate : malformed) {
            EntityResolution resolution = registry.resolve(candidate);
            assertFalse(
                    resolution.isFound(),
                    "registry must not resolve malformed or out-of-range coded id: " + candidate);
            assertTrue(
                    resolution.entity().isEmpty(),
                    "rejected coded id must not carry an entity: " + candidate);
        }
    }

    @Test
    void nullCodedIdIsRejectedWithoutException() {
        EntityResolution resolution = registry.resolve(null);
        assertFalse(resolution.isFound());
        assertTrue(resolution.entity().isEmpty());
    }

    @Test
    void boundaryCodedIdsResolveToTheirOwnEntity() {
        EntityResolution first = registry.resolve("ENT-001");
        EntityResolution last = registry.resolve("ENT-086");
        assertTrue(first.isFound());
        assertTrue(last.isFound());
        assertEquals("ENT-001", first.entity().orElseThrow().entityId());
        assertEquals("ENT-086", last.entity().orElseThrow().entityId());
    }

    @Test
    void everyResolvedEntityRespectsItsTierCeiling() {
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            assertTrue(
                    entity.baseWeight() <= entity.weightCeiling(),
                    "base weight must not exceed ceiling for " + entityId);
            assertTrue(
                    entity.baseWeight() > 0.0d,
                    "base weight must be positive for " + entityId);
        }
    }

    @Test
    void entityIdsCollectionIsImmutable() {
        assertThrows(
                UnsupportedOperationException.class,
                () -> registry.entityIds().add("ENT-999"));
    }
}
