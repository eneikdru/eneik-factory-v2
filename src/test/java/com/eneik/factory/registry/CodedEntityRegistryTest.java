package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry.
 *
 * <p>These tests try to break the registry's stated invariants rather than
 * merely confirm a happy path: the coded id set must be exactly
 * ENT-001..ENT-086, slot assignment must be deterministic, tier ceilings must
 * hold, and unknown ids must resolve to a not-found result instead of throwing
 * or returning null.</p>
 */
class CodedEntityRegistryTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void canonicalRegistryExposesExactlyEightySixEntities() {
        Set<String> ids = registry.entityIds();
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, ids.size());
        assertEquals(86, ids.size());
        assertTrue(ids.contains("ENT-001"));
        assertTrue(ids.contains("ENT-086"));
        assertFalse(ids.contains("ENT-000"));
        assertFalse(ids.contains("ENT-087"));
    }

    @Test
    void everyEntityResolvesToItself() {
        for (String id : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "expected " + id + " to resolve");
            CodedEntity entity = resolution.entity().orElseThrow();
            assertEquals(id, entity.entityId());
        }
    }

    @Test
    void slotAssignmentIsDeterministicAndBounded() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            String slot = entity.slotId();
            assertTrue(slot.startsWith("SLOT-"), "unexpected slot " + slot);
            int index = Integer.parseInt(slot.substring("SLOT-".length()));
            assertTrue(
                    index >= 0 && index < CodedEntityRegistry.SLOT_COUNT,
                    "slot index out of range: " + slot);
        }
        // Determinism: a second build yields identical slot assignments.
        CodedEntityRegistry rebuilt = CodedEntityRegistry.canonical();
        for (String id : registry.entityIds()) {
            assertEquals(
                    registry.resolve(id).entity().orElseThrow().slotId(),
                    rebuilt.resolve(id).entity().orElseThrow().slotId());
        }
    }

    @Test
    void tierCeilingsMatchTheDeclaredHardLimits() {
        assertEquals(1.0, Tier.T1.baseWeight(), 0.0);
        assertEquals(1.5, Tier.T1.weightCeiling(), 0.0);
        assertEquals(2.5, Tier.T2.baseWeight(), 0.0);
        assertEquals(4.0, Tier.T2.weightCeiling(), 0.0);
        assertEquals(5.0, Tier.T3.baseWeight(), 0.0);
        assertEquals(8.0, Tier.T3.weightCeiling(), 0.0);
    }

    @Test
    void tierOrderingIsStrictlyDescending() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
        assertTrue(Tier.T3.weightCeiling() > Tier.T2.weightCeiling());
        assertTrue(Tier.T2.weightCeiling() > Tier.T1.weightCeiling());
    }

    @Test
    void noEntityExceedsItsTierCeiling() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            assertTrue(
                    entity.baseWeight() <= entity.weightCeiling(),
                    id + " base weight exceeds its ceiling");
            assertTrue(
                    entity.weightCeiling() <= entity.tier().weightCeiling(),
                    id + " ceiling exceeds its tier ceiling");
        }
    }

    @Test
    void t1EntitiesNeverExceedOnePointFive() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(
                        entity.weightCeiling() <= 1.5,
                        id + " T1 ceiling must never exceed 1.5");
            }
        }
    }

    @Test
    void unknownAndNullIdsResolveToNotFound() {
        assertFalse(registry.resolve("ENT-999").isFound());
        assertFalse(registry.resolve("not-an-id").isFound());
        assertFalse(registry.resolve(null).isFound());
        assertTrue(registry.resolve("ENT-999").entity().isEmpty());
    }

    @Test
    void entityIdsAreSortedAscending() {
        String previous = null;
        for (String id : registry.entityIds()) {
            if (previous != null) {
                assertTrue(previous.compareTo(id) < 0, "ids not sorted: " + id);
            }
            previous = id;
        }
    }

    @Test
    void codedEntityEqualityIsValueBased() {
        CodedEntity first = registry.resolve("ENT-001").entity().orElseThrow();
        CodedEntity second = registry.resolve("ENT-001").entity().orElseThrow();
        CodedEntity other = registry.resolve("ENT-002").entity().orElseThrow();
        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        assertNotEquals(first, other);
    }
}
