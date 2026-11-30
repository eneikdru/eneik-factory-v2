package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry.
 *
 * <p>These tests deliberately try to break the registry's core invariants: that resolution is
 * keyed only by coded identifiers, that an unknown id is a normal not-found outcome rather than
 * an exception, and that the canonical registry covers exactly ENT-001..ENT-086 across
 * SLOT-00..SLOT-12.
 */
class EntityRegistryTest {

    @Test
    void canonicalRegistryCoversEveryCodedEntity() {
        EntityRegistry registry = EntityRegistry.canonical();

        Set<String> ids = registry.entityIds();
        assertEquals(EntityRegistry.ENTITY_COUNT, ids.size());
        assertTrue(ids.contains("ENT-001"));
        assertTrue(ids.contains("ENT-086"));
        assertFalse(ids.contains("ENT-000"));
        assertFalse(ids.contains("ENT-087"));
    }

    @Test
    void everyCanonicalEntityResolvesToItsOwnRecord() {
        EntityRegistry registry = EntityRegistry.canonical();

        for (String entityId : registry.entityIds()) {
            RegistryLookupResult result = registry.lookup(entityId);
            assertTrue(result.isFound(), "expected " + entityId + " to resolve");
            assertEquals(entityId, result.requestedId());
            EntityRecord record = result.record().orElseThrow();
            assertEquals(entityId, record.entityId());
            assertTrue(record.slotId().startsWith("SLOT-"));
            assertEquals(record.tier().baseWeight(), record.baseWeight(), 0.0);
            assertEquals(record.baseWeight(), record.effectiveWeight(), 0.0);
        }
    }

    @Test
    void unknownCodedIdYieldsNotFoundInsteadOfException() {
        EntityRegistry registry = EntityRegistry.canonical();

        RegistryLookupResult result = registry.lookup("ENT-999");

        assertFalse(result.isFound());
        assertEquals("ENT-999", result.requestedId());
        assertTrue(result.record().isEmpty());
    }

    @Test
    void lookupRejectsNullId() {
        EntityRegistry registry = EntityRegistry.canonical();
        assertThrows(NullPointerException.class, () -> registry.lookup(null));
    }

    @Test
    void formatEntityIdRejectsOutOfRangeIndexes() {
        assertThrows(IllegalArgumentException.class, () -> EntityRegistry.formatEntityId(0));
        assertThrows(
                IllegalArgumentException.class,
                () -> EntityRegistry.formatEntityId(EntityRegistry.ENTITY_COUNT + 1));
        assertEquals("ENT-001", EntityRegistry.formatEntityId(1));
        assertEquals("ENT-086", EntityRegistry.formatEntityId(EntityRegistry.ENTITY_COUNT));
    }

    @Test
    void formatSlotIdRejectsOutOfRangeIndexes() {
        assertThrows(IllegalArgumentException.class, () -> EntityRegistry.formatSlotId(-1));
        assertThrows(
                IllegalArgumentException.class,
                () -> EntityRegistry.formatSlotId(EntityRegistry.SLOT_COUNT));
        assertEquals("SLOT-00", EntityRegistry.formatSlotId(0));
        assertEquals("SLOT-12", EntityRegistry.formatSlotId(EntityRegistry.SLOT_COUNT - 1));
    }

    @Test
    void customRegistryResolvesOnlyRegisteredIds() {
        Map<String, EntityRecord> records = new LinkedHashMap<>();
        records.put(
                "ENT-001",
                new EntityRecord("ENT-001", "SLOT-00", Tier.T3, Tier.T3.baseWeight(), Tier.T3.baseWeight()));
        EntityRegistry registry = EntityRegistry.of(records);

        assertTrue(registry.lookup("ENT-001").isFound());
        assertFalse(registry.lookup("ENT-002").isFound());
        assertEquals(Set.of("ENT-001"), registry.entityIds());
    }

    @Test
    void entityRecordCarriesNoPlaintextNameField() {
        // Falsification attempt: reflectively prove the record type cannot carry a real name.
        for (var field : EntityRecord.class.getDeclaredFields()) {
            String name = field.getName().toLowerCase();
            assertFalse(
                    name.contains("name") || name.contains("person") || name.contains("real"),
                    "EntityRecord must not expose a plaintext name field, found: " + field.getName());
        }
    }
}
