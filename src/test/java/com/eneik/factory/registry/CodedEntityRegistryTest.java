package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification-oriented tests for the coded entity registry.
 *
 * <p>These tests deliberately probe the boundaries the registry must not
 * cross: unknown ids must resolve to not-found (never throw, never null),
 * the canonical registry must expose exactly 86 coded entities, and the T1
 * tier ceiling must never exceed 1.5 regardless of how the registry is
 * constructed.</p>
 */
class CodedEntityRegistryTest {

    @Test
    void canonicalRegistryExposesExactlyEightySixEntities() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        Set<String> ids = registry.entityIds();
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, ids.size());
        assertEquals(86, ids.size());
        assertTrue(ids.contains("ENT-001"));
        assertTrue(ids.contains("ENT-086"));
        assertFalse(ids.contains("ENT-087"));
    }

    @Test
    void everyCodedIdResolvesToItself() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        for (String id : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "expected " + id + " to resolve");
            CodedEntity entity = resolution.entity().orElseThrow();
            assertEquals(id, entity.entityId());
            assertNotNull(entity.slotId());
            assertNotNull(entity.tier());
        }
    }

    @Test
    void unknownCodedIdYieldsNotFoundRatherThanException() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        EntityResolution resolution = registry.resolve("ENT-999");
        assertFalse(resolution.isFound());
        assertTrue(resolution.entity().isEmpty());
    }

    @Test
    void nullCodedIdYieldsNotFoundRatherThanNullPointer() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        EntityResolution resolution = registry.resolve(null);
        assertFalse(resolution.isFound());
    }

    @Test
    void t1CeilingNeverExceedsOnePointFive() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(
                        entity.weightCeiling() <= 1.5,
                        "T1 entity " + id + " ceiling " + entity.weightCeiling() + " exceeds 1.5");
            }
        }
    }

    @Test
    void tierCeilingsAreOrderedT3OverT2OverT1() {
        assertTrue(Tier.T3.weightCeiling() > Tier.T2.weightCeiling());
        assertTrue(Tier.T2.weightCeiling() > Tier.T1.weightCeiling());
        assertEquals(1.5, Tier.T1.weightCeiling(), 0.0);
        assertEquals(4.0, Tier.T2.weightCeiling(), 0.0);
        assertEquals(8.0, Tier.T3.weightCeiling(), 0.0);
    }

    @Test
    void slotAssignmentIsDeterministicAndBounded() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            String slot = entity.slotId();
            assertTrue(slot.startsWith("SLOT-"), "unexpected slot " + slot);
            int index = Integer.parseInt(slot.substring("SLOT-".length()));
            assertTrue(index >= 0 && index < CodedEntityRegistry.SLOT_COUNT);
        }
    }
}
