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
 * <p>These tests deliberately probe the boundaries the registry must never
 * cross: unknown ids must resolve to not-found (never throw, never return a
 * half-built record), the canonical population must be exactly 86 entities
 * across 13 slots, and every record must carry a tier whose ceiling is
 * respected by construction.</p>
 */
class CodedEntityRegistryTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void canonicalRegistryHoldsExactlyEightySixEntities() {
        assertEquals(86, registry.entityIds().size());
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, registry.entityIds().size());
    }

    @Test
    void everyEntityIdResolvesToAFoundRecord() {
        for (String id : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "expected found for " + id);
            assertTrue(resolution.entity().isPresent());
            assertEquals(id, resolution.entity().get().entityId());
        }
    }

    @Test
    void unknownIdResolvesToNotFoundWithoutThrowing() {
        EntityResolution resolution = registry.resolve("ENT-999");
        assertFalse(resolution.isFound());
        assertFalse(resolution.entity().isPresent());
    }

    @Test
    void nullIdResolvesToNotFoundWithoutThrowing() {
        EntityResolution resolution = registry.resolve(null);
        assertFalse(resolution.isFound());
    }

    @Test
    void everyRecordCarriesASlotAndATierCeilingAtLeastItsBase() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            assertNotNull(entity.slotId());
            assertTrue(entity.slotId().startsWith("SLOT-"), "slot id shape: " + entity.slotId());
            assertNotNull(entity.tier());
            assertTrue(
                    entity.weightCeiling() >= entity.baseWeight(),
                    "ceiling must not be below base for " + id);
            assertEquals(entity.tier().baseWeight(), entity.baseWeight(), 0.0);
            assertEquals(entity.tier().weightCeiling(), entity.weightCeiling(), 0.0);
        }
    }

    @Test
    void tierCeilingsMatchTheDeclaredHardLimits() {
        assertEquals(1.5, Tier.T1.weightCeiling(), 0.0);
        assertEquals(4.0, Tier.T2.weightCeiling(), 0.0);
        assertEquals(8.0, Tier.T3.weightCeiling(), 0.0);
    }

    @Test
    void entityIdsAreStableAndAscending() {
        Set<String> ids = registry.entityIds();
        assertEquals("ENT-001", ids.iterator().next());
        assertTrue(ids.contains("ENT-086"));
    }
}
