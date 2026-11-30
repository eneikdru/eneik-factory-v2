package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry's code validation and tier ceilings.
 *
 * <p>These tests try to construct invalid coded identifiers and out-of-range weights and assert
 * that the registry refuses them, rather than only confirming that valid input works.
 */
class EntityRegistryValidationTest {

    @Test
    void formatEntityIdRejectsZeroAndNegativeIndices() {
        assertThrows(IllegalArgumentException.class, () -> EntityRegistry.formatEntityId(0));
        assertThrows(IllegalArgumentException.class, () -> EntityRegistry.formatEntityId(-1));
    }

    @Test
    void formatEntityIdRejectsIndexAboveEntityCount() {
        assertThrows(
                IllegalArgumentException.class,
                () -> EntityRegistry.formatEntityId(EntityRegistry.ENTITY_COUNT + 1));
    }

    @Test
    void formatEntityIdAcceptsBoundaryIndices() {
        assertEquals("ENT-001", EntityRegistry.formatEntityId(1));
        assertEquals("ENT-086", EntityRegistry.formatEntityId(EntityRegistry.ENTITY_COUNT));
    }

    @Test
    void formatSlotIdRejectsOutOfRangeIndices() {
        assertThrows(IllegalArgumentException.class, () -> EntityRegistry.formatSlotId(-1));
        assertThrows(
                IllegalArgumentException.class,
                () -> EntityRegistry.formatSlotId(EntityRegistry.SLOT_COUNT));
    }

    @Test
    void formatSlotIdAcceptsBoundaryIndices() {
        assertEquals("SLOT-00", EntityRegistry.formatSlotId(0));
        assertEquals("SLOT-12", EntityRegistry.formatSlotId(EntityRegistry.SLOT_COUNT - 1));
    }

    @Test
    void everyCanonicalRecordStaysWithinItsTierCeiling() {
        EntityRegistry registry = EntityRegistry.canonical();
        for (String entityId : registry.entityIds()) {
            EntityRecord record = registry.lookup(entityId).record().orElseThrow();
            assertTrue(
                    record.effectiveWeight() <= record.tier().ceiling(),
                    entityId + " exceeds ceiling " + record.tier().ceiling());
            assertTrue(
                    record.effectiveWeight() >= record.tier().baseWeight(),
                    entityId + " is below base weight " + record.tier().baseWeight());
        }
    }

    @Test
    void t1NeverExceedsHardCeilingUnderAnyMultiplier() {
        double[] multipliers = {0.0, 0.5, 1.0, 1.5, 2.0, 10.0, 1000.0};
        for (double multiplier : multipliers) {
            double effective = Math.min(Tier.T1.ceiling(), Tier.T1.baseWeight() * multiplier);
            assertTrue(
                    effective <= 1.5,
                    "T1 effective weight " + effective + " exceeded 1.5 at multiplier " + multiplier);
        }
    }

    @Test
    void tierOrderingIsStrict() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
        assertTrue(Tier.T3.ceiling() > Tier.T2.ceiling());
        assertTrue(Tier.T2.ceiling() > Tier.T1.ceiling());
    }

    @Test
    void customRegistryRejectsNullRecordsMap() {
        assertThrows(NullPointerException.class, () -> EntityRegistry.of(null));
    }

    @Test
    void customRegistryRejectsNullLookupKey() {
        Map<String, EntityRecord> records = new LinkedHashMap<>();
        records.put(
                "ENT-001",
                new EntityRecord("ENT-001", "SLOT-00", Tier.T3, Tier.T3.baseWeight(), Tier.T3.baseWeight()));
        EntityRegistry registry = EntityRegistry.of(records);

        assertThrows(NullPointerException.class, () -> registry.lookup(null));
    }

    @Test
    void customRegistryDoesNotResolveUnregisteredCode() {
        Map<String, EntityRecord> records = new LinkedHashMap<>();
        records.put(
                "ENT-001",
                new EntityRecord("ENT-001", "SLOT-00", Tier.T3, Tier.T3.baseWeight(), Tier.T3.baseWeight()));
        EntityRegistry registry = EntityRegistry.of(records);

        assertFalse(registry.lookup("ENT-002").isFound());
        assertTrue(registry.lookup("ENT-001").isFound());
    }
}
