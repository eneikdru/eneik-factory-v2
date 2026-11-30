package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry's code validation.
 *
 * <p>Popper D008: a green run on valid input proves nothing unless the same
 * code path is shown to reject malformed input. These tests deliberately feed
 * malformed coded ids and assert the registry refuses them without throwing.
 */
class CodedEntityRegistryFalsificationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void rejectsMalformedCodedIdsWithoutThrowing() {
        String[] malformed = {
            "",
            " ",
            "ENT",
            "ENT-",
            "ENT-1",
            "ENT-01",
            "ENT-0001",
            "ent-042",
            "ENT-042 ",
            " ENT-042",
            "ENT_042",
            "ENT-abc",
            "ENT-999",
            "ENT-000",
            "ENT-087",
            "ENT--042",
            "ENT-042-extra"
        };
        for (String candidate : malformed) {
            EntityResolution resolution = registry.resolve(candidate);
            assertFalse(
                resolution.isFound(),
                "registry must not resolve malformed coded id: <" + candidate + ">");
            assertTrue(
                resolution.entity().isEmpty(),
                "malformed coded id must not yield an entity: <" + candidate + ">");
        }
    }

    @Test
    void rejectsNullCodedIdWithoutThrowing() {
        EntityResolution resolution = registry.resolve(null);
        assertFalse(resolution.isFound());
        assertTrue(resolution.entity().isEmpty());
    }

    @Test
    void everyEnumeratedIdResolvesBackToItself() {
        Set<String> ids = registry.entityIds();
        assertEquals(86, ids.size(), "canonical registry must enumerate exactly 86 entities");
        for (String id : ids) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "enumerated id must resolve: " + id);
            assertEquals(
                id,
                resolution.entity().orElseThrow().entityId(),
                "resolution must round-trip the enumerated id");
        }
    }

    @Test
    void tierCeilingsAreNeverExceededByBaseWeights() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            assertTrue(
                entity.baseWeight() <= entity.weightCeiling(),
                "base weight must not exceed ceiling for " + id);
            if (entity.tier() == Tier.T1) {
                assertTrue(
                    entity.weightCeiling() <= 1.5,
                    "T1 ceiling must never exceed 1.5 for " + id);
            }
        }
    }
}
