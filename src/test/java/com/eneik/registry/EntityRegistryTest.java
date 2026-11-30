package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Unit coverage for the coded-entity registry.
 *
 * <p>These tests falsify the claim that the registry can resolve anything other than coded
 * identifiers: every assertion is expressed in terms of ENT-/SLOT- ids and numeric weights, so a
 * regression that reintroduced a real name would have to change the type, not just a value.
 */
class EntityRegistryTest {

    @Test
    void canonicalRegistryCoversEveryEntityAndSlot() {
        EntityRegistry registry = EntityRegistry.canonical();

        Set<String> ids = registry.entityIds();
        assertEquals(EntityRegistry.ENTITY_COUNT, ids.size(), "entity count must be 86");
        assertTrue(ids.contains("ENT-001"), "first entity id must be present");
        assertTrue(ids.contains("ENT-086"), "last entity id must be present");

        for (int index = 1; index <= EntityRegistry.ENTITY_COUNT; index++) {
            String entityId = EntityRegistry.formatEntityId(index);
            RegistryLookupResult result = registry.lookup(entityId);
            assertTrue(result.isFound(), "entity must resolve: " + entityId);
            EntityRecord record = result.record().orElseThrow();
            assertEquals(entityId, record.entityId());
            assertTrue(
                    record.slotId().matches("SLOT-0[0-9]|SLOT-1[0-2]"),
                    "slot id must be SLOT-00..SLOT-12, was " + record.slotId());
        }
    }

    @Test
    void slotAssignmentIsRoundRobinOverThirteenSlots() {
        EntityRegistry registry = EntityRegistry.canonical();

        assertEquals("SLOT-00", registry.lookup("ENT-001").record().orElseThrow().slotId());
        assertEquals("SLOT-12", registry.lookup("ENT-013").record().orElseThrow().slotId());
        assertEquals("SLOT-00", registry.lookup("ENT-014").record().orElseThrow().slotId());
    }

    @Test
    void tierBaseWeightsAndCeilingsMatchTheDeclaredModel() {
        assertEquals(5.0, Tier.T3.baseWeight(), 0.0);
        assertEquals(8.0, Tier.T3.ceiling(), 0.0);
        assertEquals(2.5, Tier.T2.baseWeight(), 0.0);
        assertEquals(4.0, Tier.T2.ceiling(), 0.0);
        assertEquals(1.0, Tier.T1.baseWeight(), 0.0);
        assertEquals(1.5, Tier.T1.ceiling(), 0.0);

        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight(), "T3 must outrank T2");
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight(), "T2 must outrank T1");
        assertTrue(Tier.T3.ceiling() > Tier.T2.ceiling(), "T3 ceiling must exceed T2 ceiling");
        assertTrue(Tier.T2.ceiling() > Tier.T1.ceiling(), "T2 ceiling must exceed T1 ceiling");
    }

    @Test
    void canonicalRecordsStartAtTheirTierBaseWeightAndNeverExceedTheCeiling() {
        EntityRegistry registry = EntityRegistry.canonical();

        for (String entityId : registry.entityIds()) {
            EntityRecord record = registry.lookup(entityId).record().orElseThrow();
            assertEquals(
                    record.tier().baseWeight(),
                    record.baseWeight(),
                    0.0,
                    "base weight must equal tier base weight for " + entityId);
            assertEquals(
                    record.baseWeight(),
                    record.effectiveWeight(),
                    0.0,
                    "effective weight must start at base weight for " + entityId);
            assertTrue(
                    record.effectiveWeight() <= record.tier().ceiling(),
                    "effective weight must not exceed tier ceiling for " + entityId);
        }
    }

    @Test
    void unknownEntityYieldsNotFoundInsteadOfThrowing() {
        EntityRegistry registry = EntityRegistry.canonical();

        RegistryLookupResult result = registry.lookup("ENT-999");
        assertFalse(result.isFound(), "unknown entity must not resolve");
        assertEquals("ENT-999", result.requestedId());
        assertTrue(result.record().isEmpty(), "not-found result must carry no record");
    }

    @Test
    void idFormattersRejectOutOfRangeIndices() {
        assertThrows(IllegalArgumentException.class, () -> EntityRegistry.formatEntityId(0));
        assertThrows(IllegalArgumentException.class, () -> EntityRegistry.formatEntityId(87));
        assertThrows(IllegalArgumentException.class, () -> EntityRegistry.formatSlotId(-1));
        assertThrows(IllegalArgumentException.class, () -> EntityRegistry.formatSlotId(13));
    }
}
