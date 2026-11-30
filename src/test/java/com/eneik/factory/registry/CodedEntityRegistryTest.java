package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry.
 *
 * <p>These tests try to break the registry's invariants rather than merely
 * confirm a happy path: the T1 hard ceiling must hold for every entity, the
 * canonical registry must contain exactly 86 coded entities across 13 slots,
 * and unknown or malformed ids must resolve to not-found instead of throwing
 * or returning a null dereference.</p>
 */
class CodedEntityRegistryTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void canonicalRegistryContainsExactlyEightySixEntities() {
        Set<String> ids = registry.entityIds();
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, ids.size());
        assertEquals(86, ids.size());
        assertTrue(ids.contains("ENT-001"));
        assertTrue(ids.contains("ENT-086"));
        assertFalse(ids.contains("ENT-087"));
    }

    @Test
    void everyEntityResolvesToItsOwnCodedId() {
        for (String id : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "expected " + id + " to resolve");
            assertEquals(id, resolution.entity().orElseThrow().entityId());
        }
    }

    @Test
    void t1NeverExceedsItsHardCeiling() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(
                        entity.weightCeiling() <= 1.5,
                        "T1 ceiling must never exceed 1.5 but " + id + " had " + entity.weightCeiling());
                assertTrue(
                        entity.baseWeight() <= entity.weightCeiling(),
                        "base weight must not exceed ceiling for " + id);
            }
        }
    }

    @Test
    void tierOrderingIsStrictlyDescending() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
        assertTrue(Tier.T3.weightCeiling() > Tier.T2.weightCeiling());
        assertTrue(Tier.T2.weightCeiling() > Tier.T1.weightCeiling());
    }

    @Test
    void unknownIdResolvesToNotFound() {
        assertFalse(registry.resolve("ENT-999").isFound());
        assertFalse(registry.resolve("not-a-coded-id").isFound());
        assertFalse(registry.resolve("").isFound());
    }

    @Test
    void nullIdResolvesToNotFoundWithoutThrowing() {
        assertFalse(registry.resolve(null).isFound());
    }

    @Test
    void slotAssignmentIsDeterministicAndBounded() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            assertTrue(entity.slotId().startsWith("SLOT-"), "slot id shape for " + id);
            int slotIndex = Integer.parseInt(entity.slotId().substring("SLOT-".length()));
            assertTrue(slotIndex >= 0 && slotIndex < CodedEntityRegistry.SLOT_COUNT);
        }
    }
}
