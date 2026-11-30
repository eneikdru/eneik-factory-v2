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
 * <p>These tests try to break the registry's invariants rather than confirm
 * that a happy path returns something: the entity count, the coded-id format,
 * the tier ceilings and the not-found behaviour are each asserted against a
 * concrete counterexample.</p>
 */
class CodedEntityRegistryTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void canonicalRegistryExposesExactlyEightySixCodedEntities() {
        Set<String> ids = registry.entityIds();
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, ids.size());
        assertEquals(86, ids.size());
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
    void codedIdsFollowTheEntNnnFormat() {
        assertTrue(registry.entityIds().contains("ENT-001"));
        assertTrue(registry.entityIds().contains("ENT-086"));
        assertFalse(registry.entityIds().contains("ENT-087"));
        assertFalse(registry.entityIds().contains("ENT-000"));
    }

    @Test
    void unknownCodedIdYieldsNotFoundRatherThanException() {
        EntityResolution resolution = registry.resolve("ENT-999");
        assertFalse(resolution.isFound());
        assertTrue(resolution.entity().isEmpty());
    }

    @Test
    void nullCodedIdYieldsNotFoundRatherThanNullPointer() {
        EntityResolution resolution = registry.resolve(null);
        assertFalse(resolution.isFound());
        assertTrue(resolution.entity().isEmpty());
    }

    @Test
    void t1NeverExceedsItsHardCeilingOfOnePointFive() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(
                        entity.weightCeiling() <= 1.5,
                        "T1 ceiling must never exceed 1.5 but " + id + " had " + entity.weightCeiling());
                assertTrue(
                        entity.baseWeight() <= entity.weightCeiling(),
                        "base weight must not exceed ceiling for " + id);
            }
        }
    }

    @Test
    void tierCeilingsAreStrictlyOrderedT3OverT2OverT1() {
        assertTrue(Tier.T3.weightCeiling() > Tier.T2.weightCeiling());
        assertTrue(Tier.T2.weightCeiling() > Tier.T1.weightCeiling());
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
    }

    @Test
    void everyEntityCarriesASlotAndATier() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            assertNotNull(entity.slotId());
            assertTrue(entity.slotId().startsWith("SLOT-"), "unexpected slot " + entity.slotId());
            assertNotNull(entity.tier());
        }
    }
}
