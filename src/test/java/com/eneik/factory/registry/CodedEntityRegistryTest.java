package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry.
 *
 * <p>These tests deliberately try to break the registry's invariants rather
 * than merely confirming that a lookup succeeds: they assert the exact entity
 * count, that every coded id resolves, that unknown ids never throw, and that
 * the T1 hard ceiling of 1.5 can never be exceeded by any registry record.</p>
 */
class CodedEntityRegistryTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void canonicalRegistryContainsExactlyEightySixEntities() {
        assertEquals(86, CodedEntityRegistry.ENTITY_COUNT);
        assertEquals(86, registry.entityIds().size());
    }

    @Test
    void everyCodedIdResolvesToItself() {
        for (String id : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "expected " + id + " to resolve");
            assertEquals(id, resolution.entity().orElseThrow().entityId());
        }
    }

    @Test
    void unknownAndNullIdsYieldNotFoundWithoutThrowing() {
        assertFalse(registry.resolve("ENT-999").isFound());
        assertFalse(registry.resolve("not-a-code").isFound());
        assertFalse(registry.resolve(null).isFound());
    }

    @Test
    void tierOneNeverExceedsHardCeilingOfOnePointFive() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(
                        entity.baseWeight() <= 1.5,
                        id + " T1 base weight exceeds 1.5: " + entity.baseWeight());
                assertTrue(
                        entity.weightCeiling() <= 1.5,
                        id + " T1 ceiling exceeds 1.5: " + entity.weightCeiling());
            }
        }
    }

    @Test
    void tierOrderingIsStrictlyT3OverT2OverT1() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
        assertTrue(Tier.T3.weightCeiling() > Tier.T2.weightCeiling());
        assertTrue(Tier.T2.weightCeiling() > Tier.T1.weightCeiling());
    }

    @Test
    void entityIdsAreAscendingAndWellFormed() {
        Set<String> ids = registry.entityIds();
        String previous = null;
        for (String id : ids) {
            assertTrue(id.matches("ENT-\\d{3}"), "malformed coded id: " + id);
            if (previous != null) {
                assertTrue(previous.compareTo(id) < 0, "ids not ascending at " + id);
            }
            previous = id;
        }
    }
}
