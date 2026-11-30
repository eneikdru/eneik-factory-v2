package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry.
 *
 * <p>These tests try to break the registry's two load-bearing invariants: that
 * a coded id is the only identifier exposed (no real-name path exists), and
 * that the T1 ceiling of 1.5 can never be exceeded by any record the registry
 * hands out.</p>
 */
class CodedEntityRegistryTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void canonicalRegistryExposesExactlyTheDeclaredEntityCount() {
        Set<String> ids = registry.entityIds();
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, ids.size());
        assertTrue(ids.contains("ENT-001"));
        assertTrue(ids.contains("ENT-086"));
    }

    @Test
    void everyCodedIdResolvesToARecordWithTheSameId() {
        for (String id : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "expected " + id + " to resolve");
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
    void t1RecordsNeverExceedTheHardCeilingOfOnePointFive() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(
                        entity.weightCeiling() <= 1.5,
                        id + " T1 ceiling must never exceed 1.5 but was "
                                + entity.weightCeiling());
                assertTrue(
                        entity.baseWeight() <= entity.weightCeiling(),
                        id + " base weight must not exceed its own ceiling");
            }
        }
    }

    @Test
    void tierOrderingIsStrictlyDescendingFromT3ToT1() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
        assertTrue(Tier.T3.weightCeiling() > Tier.T2.weightCeiling());
        assertTrue(Tier.T2.weightCeiling() > Tier.T1.weightCeiling());
    }

    @Test
    void slotAssignmentIsDeterministicAndWithinRange() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            String slot = entity.slotId();
            assertTrue(slot.startsWith("SLOT-"), "unexpected slot id: " + slot);
            int index = Integer.parseInt(slot.substring("SLOT-".length()));
            assertTrue(index >= 0 && index < CodedEntityRegistry.SLOT_COUNT);
        }
    }
}
