package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for the coded entity registry.
 *
 * <p>These tests pin the zero-leak invariants of the registry: only coded identifiers exist, the
 * canonical registry covers ENT-001..ENT-086 across SLOT-00..SLOT-12, and every record respects
 * its tier's rigid ceiling.
 */
class EntityRegistryTest {

    private final EntityRegistry registry = EntityRegistry.canonical();

    @Test
    void canonicalRegistryCoversAllEightySixEntities() {
        Set<String> ids = registry.entityIds();
        assertEquals(EntityRegistry.ENTITY_COUNT, ids.size());
        assertTrue(ids.contains("ENT-001"));
        assertTrue(ids.contains("ENT-086"));
        assertFalse(ids.contains("ENT-000"));
        assertFalse(ids.contains("ENT-087"));
    }

    @Test
    void everyEntityResolvesToAFoundRecord() {
        for (int index = 1; index <= EntityRegistry.ENTITY_COUNT; index++) {
            String entityId = EntityRegistry.formatEntityId(index);
            RegistryLookupResult result = registry.lookup(entityId);
            assertTrue(result.isFound(), "expected found for " + entityId);
            assertEquals(entityId, result.requestedId());
            assertTrue(result.record().isPresent());
            assertEquals(entityId, result.record().get().entityId());
        }
    }

    @Test
    void slotsAreDistributedRoundRobinOverThirteenSlots() {
        for (int index = 1; index <= EntityRegistry.ENTITY_COUNT; index++) {
            String entityId = EntityRegistry.formatEntityId(index);
            String expectedSlot = EntityRegistry.formatSlotId((index - 1) % EntityRegistry.SLOT_COUNT);
            EntityRecord record = registry.lookup(entityId).record().orElseThrow();
            assertEquals(expectedSlot, record.slotId());
        }
        assertEquals("SLOT-00", registry.lookup("ENT-001").record().orElseThrow().slotId());
        assertEquals("SLOT-12", registry.lookup("ENT-013").record().orElseThrow().slotId());
    }

    @Test
    void unknownEntityYieldsNotFoundInsteadOfException() {
        RegistryLookupResult result = registry.lookup("ENT-999");
        assertFalse(result.isFound());
        assertTrue(result.record().isEmpty());
        assertEquals("ENT-999", result.requestedId());
    }

    @Test
    void tiersFollowPositionalThirds() {
        assertEquals(Tier.T3, registry.lookup("ENT-001").record().orElseThrow().tier());
        assertEquals(Tier.T3, registry.lookup("ENT-028").record().orElseThrow().tier());
        assertEquals(Tier.T2, registry.lookup("ENT-029").record().orElseThrow().tier());
        assertEquals(Tier.T2, registry.lookup("ENT-057").record().orElseThrow().tier());
        assertEquals(Tier.T1, registry.lookup("ENT-058").record().orElseThrow().tier());
        assertEquals(Tier.T1, registry.lookup("ENT-086").record().orElseThrow().tier());
    }

    @Test
    void tierBaseWeightsAndCeilingsAreRigid() {
        assertEquals(5.0, Tier.T3.baseWeight(), 0.0);
        assertEquals(8.0, Tier.T3.ceiling(), 0.0);
        assertEquals(2.5, Tier.T2.baseWeight(), 0.0);
        assertEquals(4.0, Tier.T2.ceiling(), 0.0);
        assertEquals(1.0, Tier.T1.baseWeight(), 0.0);
        assertEquals(1.5, Tier.T1.ceiling(), 0.0);
    }

    @Test
    void everyRecordStartsAtItsTierBaseWeightAndRespectsCeiling() {
        for (String entityId : registry.entityIds()) {
            EntityRecord record = registry.lookup(entityId).record().orElseThrow();
            assertEquals(record.tier().baseWeight(), record.baseWeight(), 0.0);
            assertEquals(record.tier().baseWeight(), record.effectiveWeight(), 0.0);
            assertTrue(
                    record.effectiveWeight() <= record.tier().ceiling(),
                    "effective weight above ceiling for " + entityId);
        }
    }

    @Test
    void formatEntityIdRejectsOutOfRangeIndexes() {
        assertThrows(IllegalArgumentException.class, () -> EntityRegistry.formatEntityId(0));
        assertThrows(
                IllegalArgumentException.class,
                () -> EntityRegistry.formatEntityId(EntityRegistry.ENTITY_COUNT + 1));
    }

    @Test
    void formatSlotIdRejectsOutOfRangeIndexes() {
        assertThrows(IllegalArgumentException.class, () -> EntityRegistry.formatSlotId(-1));
        assertThrows(
                IllegalArgumentException.class,
                () -> EntityRegistry.formatSlotId(EntityRegistry.SLOT_COUNT));
    }

    @Test
    void lookupResultEqualityIsValueBased() {
        RegistryLookupResult first = registry.lookup("ENT-001");
        RegistryLookupResult second = registry.lookup("ENT-001");
        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        assertEquals(RegistryLookupResult.notFound("ENT-999"), RegistryLookupResult.notFound("ENT-999"));
    }
}
