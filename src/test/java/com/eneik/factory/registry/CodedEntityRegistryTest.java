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
 * <p>These tests deliberately try to break the registry's invariants rather
 * than merely confirm that a lookup returns something. Each test names the
 * counterexample it searches for.</p>
 */
class CodedEntityRegistryTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void canonicalRegistryExposesExactlyEightySixEntities() {
        Set<String> ids = registry.entityIds();
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, ids.size(),
                "registry must expose exactly 86 coded entities");
        assertEquals(86, ids.size());
    }

    @Test
    void everyCodedIdResolvesToItself() {
        for (String id : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "coded id must resolve: " + id);
            assertEquals(id, resolution.entity().orElseThrow().entityId());
        }
    }

    @Test
    void unknownAndNullIdsYieldNotFoundRatherThanThrowing() {
        assertFalse(registry.resolve("ENT-999").isFound());
        assertFalse(registry.resolve("not-a-coded-id").isFound());
        assertFalse(registry.resolve(null).isFound());
    }

    @Test
    void slotAssignmentStaysWithinTheThirteenSlotSpace() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            assertNotNull(entity.slotId());
            assertTrue(entity.slotId().matches("SLOT-0[0-9]|SLOT-1[0-2]"),
                    "slot id out of range: " + entity.slotId());
        }
    }

    @Test
    void t1CeilingIsNeverExceededByAnyRegistryRecord() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(entity.weightCeiling() <= 1.5,
                        "T1 ceiling must never exceed 1.5, saw "
                                + entity.weightCeiling() + " for " + id);
                assertTrue(entity.baseWeight() <= entity.weightCeiling(),
                        "base weight must not exceed ceiling for " + id);
            }
        }
    }

    @Test
    void tierOrderingIsStrictlyDescending() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
        assertTrue(Tier.T3.weightCeiling() > Tier.T2.weightCeiling());
        assertTrue(Tier.T2.weightCeiling() > Tier.T1.weightCeiling());
    }

    @Test
    void registryExposesNoRealNameField() {
        // The coded entity type must carry only coded identifiers and weights.
        for (var field : CodedEntity.class.getDeclaredFields()) {
            String name = field.getName().toLowerCase();
            assertFalse(name.contains("name"),
                    "CodedEntity must not carry a name field: " + field.getName());
        }
    }
}
