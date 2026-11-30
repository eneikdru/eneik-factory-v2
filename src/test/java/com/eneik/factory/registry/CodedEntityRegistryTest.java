package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry.
 *
 * <p>These tests try to break the registry's invariants rather than merely
 * observe that a lookup succeeds: they assert the exact entity count, that
 * every coded id resolves, that unknown ids never throw, and that the T1
 * weight ceiling is a hard bound no tier assignment can exceed.</p>
 */
class CodedEntityRegistryTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    @DisplayName("registry exposes exactly 86 coded entities")
    void exposesExactlyEightySixEntities() {
        assertEquals(86, CodedEntityRegistry.ENTITY_COUNT);
        assertEquals(86, registry.entityIds().size());
    }

    @Test
    @DisplayName("every coded id ENT-001..ENT-086 resolves to a record")
    void everyCodedIdResolves() {
        for (int i = 1; i <= CodedEntityRegistry.ENTITY_COUNT; i++) {
            String entityId = CodedEntityRegistry.formatEntityId(i);
            EntityResolution resolution = registry.resolve(entityId);
            assertTrue(resolution.isFound(), "expected " + entityId + " to resolve");
            CodedEntity entity = resolution.entity().orElseThrow();
            assertEquals(entityId, entity.entityId());
            assertNotNull(entity.slotId());
            assertNotNull(entity.tier());
        }
    }

    @Test
    @DisplayName("unknown and null ids yield not-found instead of throwing")
    void unknownIdsYieldNotFound() {
        assertFalse(registry.resolve("ENT-999").isFound());
        assertFalse(registry.resolve("not-a-coded-id").isFound());
        assertFalse(registry.resolve(null).isFound());
    }

    @Test
    @DisplayName("T1 entities never carry a weight ceiling above 1.5")
    void t1CeilingIsHardBound() {
        Set<String> ids = registry.entityIds();
        int t1Count = 0;
        for (String id : ids) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                t1Count++;
                assertTrue(
                        entity.weightCeiling() <= 1.5,
                        id + " T1 ceiling must not exceed 1.5 but was " + entity.weightCeiling());
                assertTrue(
                        entity.baseWeight() <= entity.weightCeiling(),
                        id + " base weight must not exceed its ceiling");
            }
        }
        assertTrue(t1Count > 0, "expected at least one T1 entity to exercise the bound");
    }

    @Test
    @DisplayName("tier ordering T3 > T2 > T1 holds for base weights and ceilings")
    void tierOrderingHolds() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
        assertTrue(Tier.T3.weightCeiling() > Tier.T2.weightCeiling());
        assertTrue(Tier.T2.weightCeiling() > Tier.T1.weightCeiling());
        assertEquals(1.5, Tier.T1.weightCeiling(), 0.0);
        assertEquals(4.0, Tier.T2.weightCeiling(), 0.0);
        assertEquals(8.0, Tier.T3.weightCeiling(), 0.0);
    }

    @Test
    @DisplayName("slot assignment is deterministic and bounded to SLOT-00..SLOT-12")
    void slotAssignmentIsDeterministic() {
        CodedEntityRegistry second = CodedEntityRegistry.canonical();
        for (String id : registry.entityIds()) {
            CodedEntity first = registry.resolve(id).entity().orElseThrow();
            CodedEntity again = second.resolve(id).entity().orElseThrow();
            assertEquals(first, again, "registry construction must be deterministic for " + id);
            assertTrue(
                    first.slotId().matches("SLOT-0[0-9]|SLOT-1[0-2]"),
                    "unexpected slot id " + first.slotId());
        }
    }
}
