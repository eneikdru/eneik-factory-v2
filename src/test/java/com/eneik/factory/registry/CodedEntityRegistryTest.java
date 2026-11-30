package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry.
 *
 * <p>Each test states the input that would break the invariant and asserts the
 * invariant holds for it. A green run here is a failed attempt at
 * falsification, not a proof of correctness.</p>
 */
class CodedEntityRegistryTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void canonicalRegistryExposesExactlyEightySixEntities() {
        Set<String> ids = registry.entityIds();
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, ids.size());
        assertEquals(86, ids.size());
    }

    @Test
    void everyEntityIdResolvesToItself() {
        for (String id : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "expected " + id + " to resolve");
            assertEquals(id, resolution.entity().orElseThrow().entityId());
        }
    }

    @Test
    void unknownAndNullIdsYieldNotFoundRatherThanThrowing() {
        assertFalse(registry.resolve("ENT-087").isFound());
        assertFalse(registry.resolve("ENT-000").isFound());
        assertFalse(registry.resolve("not-an-entity").isFound());
        assertFalse(registry.resolve(null).isFound());
    }

    @Test
    void slotAssignmentCoversAllThirteenSlots() {
        Set<String> slots = new java.util.TreeSet<>();
        for (String id : registry.entityIds()) {
            slots.add(registry.resolve(id).entity().orElseThrow().slotId());
        }
        assertEquals(CodedEntityRegistry.SLOT_COUNT, slots.size());
        assertTrue(slots.contains("SLOT-00"));
        assertTrue(slots.contains("SLOT-12"));
    }

    @Test
    void t1CeilingIsNeverExceededByAnyRegisteredEntity() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(
                        entity.weightCeiling() <= 1.5,
                        "T1 entity " + id + " ceiling " + entity.weightCeiling() + " exceeds 1.5");
                assertTrue(
                        entity.baseWeight() <= entity.weightCeiling(),
                        "T1 entity " + id + " base weight exceeds its ceiling");
            }
        }
    }

    @Test
    void tierOrderingIsStrictlyT3OverT2OverT1() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
        assertTrue(Tier.T3.weightCeiling() > Tier.T2.weightCeiling());
        assertTrue(Tier.T2.weightCeiling() > Tier.T1.weightCeiling());
        assertEquals(5.0, Tier.T3.baseWeight(), 0.0);
        assertEquals(8.0, Tier.T3.weightCeiling(), 0.0);
        assertEquals(2.5, Tier.T2.baseWeight(), 0.0);
        assertEquals(4.0, Tier.T2.weightCeiling(), 0.0);
        assertEquals(1.0, Tier.T1.baseWeight(), 0.0);
        assertEquals(1.5, Tier.T1.weightCeiling(), 0.0);
    }

    @Test
    void entityIdsAreFormattedAsZeroPaddedCodes() {
        assertEquals("ENT-001", CodedEntityRegistry.formatEntityId(1));
        assertEquals("ENT-086", CodedEntityRegistry.formatEntityId(86));
        assertEquals("SLOT-00", CodedEntityRegistry.formatSlotId(0));
        assertEquals("SLOT-12", CodedEntityRegistry.formatSlotId(12));
    }
}
