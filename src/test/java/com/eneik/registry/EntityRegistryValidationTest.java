package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for coded-entity registry validation.
 *
 * <p>These tests deliberately feed malformed and out-of-range coded identifiers to
 * prove the registry refuses them, rather than only proving it accepts well-formed
 * input. Every assertion is deterministic: no randomness, no wall-clock, no
 * generated identifiers.
 */
class EntityRegistryValidationTest {

    @Test
    void canonicalRegistryCoversEveryCodedEntity() {
        EntityRegistry registry = EntityRegistry.canonical();

        assertEquals(EntityRegistry.ENTITY_COUNT, registry.entityIds().size());
        assertTrue(registry.entityIds().contains("ENT-001"));
        assertTrue(registry.entityIds().contains("ENT-086"));
    }

    @Test
    void unknownCodedEntityYieldsNotFoundRatherThanException() {
        EntityRegistry registry = EntityRegistry.canonical();

        RegistryLookupResult result = registry.lookup("ENT-999");

        assertNotNull(result);
        assertFalse(result.isFound(), "unknown coded entity must resolve to not-found");
    }

    @Test
    void formatEntityIdRejectsOutOfRangeIndex() {
        assertThrows(IllegalArgumentException.class, () -> EntityRegistry.formatEntityId(0));
        assertThrows(
                IllegalArgumentException.class,
                () -> EntityRegistry.formatEntityId(EntityRegistry.ENTITY_COUNT + 1));
    }

    @Test
    void formatSlotIdRejectsOutOfRangeIndex() {
        assertThrows(IllegalArgumentException.class, () -> EntityRegistry.formatSlotId(-1));
        assertThrows(
                IllegalArgumentException.class,
                () -> EntityRegistry.formatSlotId(EntityRegistry.SLOT_COUNT));
    }

    @Test
    void lookupRejectsNullCodedEntity() {
        EntityRegistry registry = EntityRegistry.canonical();

        assertThrows(NullPointerException.class, () -> registry.lookup(null));
    }

    @Test
    void ofRejectsNullRecordMap() {
        assertThrows(NullPointerException.class, () -> EntityRegistry.of(null));
    }

    @Test
    void customRegistryResolvesOnlyItsOwnCodes() {
        Map<String, EntityRecord> records = new LinkedHashMap<>();
        records.put(
                "ENT-001",
                new EntityRecord("ENT-001", "SLOT-00", Tier.T3, Tier.T3.baseWeight(), Tier.T3.baseWeight()));
        EntityRegistry registry = EntityRegistry.of(records);

        assertTrue(registry.lookup("ENT-001").isFound());
        assertFalse(registry.lookup("ENT-002").isFound());
    }
}
