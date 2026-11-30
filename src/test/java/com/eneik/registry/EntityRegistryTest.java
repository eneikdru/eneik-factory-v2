package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry.
 *
 * <p>These tests deliberately try to break the registry: unknown ids, malformed
 * catalogue input, and attempts to construct a record above its tier ceiling.
 * A green run here is a failed attempt at falsification, not a proof of
 * correctness.
 */
class EntityRegistryTest {

    @Test
    void canonicalRegistryCoversEveryCodedEntity() {
        EntityRegistry registry = EntityRegistry.canonical();

        assertEquals(EntityRegistry.ENTITY_COUNT, registry.entityIds().size());
        assertTrue(registry.entityIds().contains("ENT-001"));
        assertTrue(registry.entityIds().contains("ENT-086"));
    }

    @Test
    void unknownEntityIdYieldsNotFoundInsteadOfException() {
        EntityRegistry registry = EntityRegistry.canonical();

        RegistryLookupResult result = registry.lookup("ENT-999");

        assertFalse(result.isFound());
        assertTrue(result.record().isEmpty());
        assertEquals("ENT-999", result.requestedId());
    }

    @Test
    void knownEntityIdResolvesToItsRecord() {
        EntityRegistry registry = EntityRegistry.canonical();

        RegistryLookupResult result = registry.lookup("ENT-001");

        assertTrue(result.isFound());
        EntityRecord record = result.record().orElseThrow();
        assertEquals("ENT-001", record.entityId());
        assertEquals(Tier.T3, record.tier());
    }

    @Test
    void t1CeilingIsNeverExceededByAnyCanonicalRecord() {
        EntityRegistry registry = EntityRegistry.canonical();

        for (String entityId : registry.entityIds()) {
            EntityRecord record = registry.lookup(entityId).record().orElseThrow();
            assertTrue(
                    record.effectiveWeight() <= record.tier().ceiling(),
                    "effective weight above tier ceiling for " + entityId);
        }
    }

    @Test
    void t1HardCeilingIsOnePointFive() {
        assertEquals(1.5, Tier.T1.ceiling(), 0.0);
        assertEquals(1.0, Tier.T1.baseWeight(), 0.0);
    }

    @Test
    void tierOrderingIsStrictlyDescending() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
        assertTrue(Tier.T3.ceiling() > Tier.T2.ceiling());
        assertTrue(Tier.T2.ceiling() > Tier.T1.ceiling());
    }

    @Test
    void malformedCatalogueWithOutOfRangeIndexIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> EntityRegistry.formatEntityId(0));
        assertThrows(IllegalArgumentException.class, () -> EntityRegistry.formatEntityId(87));
        assertThrows(IllegalArgumentException.class, () -> EntityRegistry.formatSlotId(-1));
        assertThrows(IllegalArgumentException.class, () -> EntityRegistry.formatSlotId(13));
    }

    @Test
    void nullRecordMapIsRejected() {
        assertThrows(NullPointerException.class, () -> EntityRegistry.of(null));
    }

    @Test
    void customRegistryResolvesOnlyItsOwnRecords() {
        Map<String, EntityRecord> records = new LinkedHashMap<>();
        records.put("ENT-001", new EntityRecord("ENT-001", "SLOT-00", Tier.T1, 1.0, 1.0));

        EntityRegistry registry = EntityRegistry.of(records);

        assertTrue(registry.lookup("ENT-001").isFound());
        assertFalse(registry.lookup("ENT-002").isFound());
    }
}
