package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for {@link CodedEntityRegistry}.
 *
 * <p>These tests deliberately try to break the registry's invariants rather
 * than confirm the happy path: the T1 hard ceiling, deterministic slot
 * assignment, and safe handling of unknown or null ids.</p>
 */
class CodedEntityRegistryTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void canonicalRegistryExposesExactlyEightySixEntities() {
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, 86);
        assertEquals(86, registry.entityIds().size());
    }

    @Test
    void everyCodedIdResolvesToItself() {
        for (String id : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "expected " + id + " to resolve");
            CodedEntity entity = resolution.entity().orElseThrow();
            assertEquals(id, entity.entityId());
        }
    }

    @Test
    void t1NeverExceedsItsHardCeiling() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(
                        entity.baseWeight() <= 1.5,
                        "T1 base weight must never exceed 1.5 but " + id + " was " + entity.baseWeight());
                assertTrue(
                        entity.weightCeiling() <= 1.5,
                        "T1 ceiling must never exceed 1.5 but " + id + " was " + entity.weightCeiling());
            }
        }
    }

    @Test
    void tierOrderingIsStrictlyT3OverT2OverT1() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
        assertTrue(Tier.T3.weightCeiling() > Tier.T2.weightCeiling());
        assertTrue(Tier.T2.weightCeiling() > Tier.T1.weightCeiling());
    }

    @Test
    void slotAssignmentIsDeterministicAndBounded() {
        Set<String> slots = new java.util.TreeSet<>();
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            assertNotNull(entity.slotId());
            assertTrue(entity.slotId().startsWith("SLOT-"));
            slots.add(entity.slotId());
        }
        assertEquals(CodedEntityRegistry.SLOT_COUNT, slots.size());
    }

    @Test
    void unknownIdYieldsNotFoundRatherThanThrowing() {
        EntityResolution resolution = registry.resolve("ENT-999");
        assertFalse(resolution.isFound());
        assertTrue(resolution.entity().isEmpty());
    }

    @Test
    void nullIdYieldsNotFoundRatherThanNullPointer() {
        EntityResolution resolution = registry.resolve(null);
        assertFalse(resolution.isFound());
        assertTrue(resolution.entity().isEmpty());
    }
}
