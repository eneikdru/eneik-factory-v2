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
 * <p>These tests deliberately try to break the registry's invariants: an
 * unknown or malformed code must never resolve, the entity count must be
 * exactly 86, and the tier ordering T3 &gt; T2 &gt; T1 with the T1 hard
 * ceiling of 1.5 must hold for every record.</p>
 */
class CodedEntityRegistryTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void canonicalRegistryContainsExactlyEightySixEntities() {
        assertEquals(86, registry.entityIds().size());
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, registry.entityIds().size());
    }

    @Test
    void everyCodedIdResolvesToItself() {
        for (String entityId : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(entityId);
            assertTrue(resolution.isFound(), "expected " + entityId + " to resolve");
            assertEquals(entityId, resolution.entity().orElseThrow().entityId());
        }
    }

    @Test
    void unknownCodeDoesNotResolve() {
        assertFalse(registry.resolve("ENT-087").isFound());
        assertFalse(registry.resolve("ENT-000").isFound());
        assertFalse(registry.resolve("not-a-code").isFound());
        assertFalse(registry.resolve("").isFound());
    }

    @Test
    void nullCodeDoesNotResolveAndDoesNotThrow() {
        EntityResolution resolution = registry.resolve(null);
        assertNotNull(resolution);
        assertFalse(resolution.isFound());
    }

    @Test
    void tierOrderingIsStrictlyDescending() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
        assertTrue(Tier.T3.weightCeiling() > Tier.T2.weightCeiling());
        assertTrue(Tier.T2.weightCeiling() > Tier.T1.weightCeiling());
    }

    @Test
    void t1NeverExceedsItsHardCeiling() {
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(
                        entity.baseWeight() <= 1.5,
                        entityId + " T1 base weight exceeds hard ceiling: " + entity.baseWeight());
                assertTrue(
                        entity.weightCeiling() <= 1.5,
                        entityId + " T1 ceiling exceeds hard ceiling: " + entity.weightCeiling());
            }
        }
    }

    @Test
    void everyRecordCarriesItsTierWeights() {
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            assertEquals(entity.tier().baseWeight(), entity.baseWeight(), 0.0);
            assertEquals(entity.tier().weightCeiling(), entity.weightCeiling(), 0.0);
        }
    }

    @Test
    void slotAssignmentIsDeterministicAndBounded() {
        Set<String> slots = new java.util.TreeSet<>();
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            slots.add(entity.slotId());
            assertTrue(
                    entity.slotId().matches("SLOT-\\d{2}"),
                    "slot id has unexpected shape: " + entity.slotId());
        }
        assertEquals(CodedEntityRegistry.SLOT_COUNT, slots.size());
    }

    @Test
    void entityIdsAreImmutableSnapshot() {
        Set<String> first = registry.entityIds();
        try {
            first.add("ENT-999");
        } catch (UnsupportedOperationException expected) {
            // expected: the snapshot must not be mutable
        }
        assertFalse(registry.entityIds().contains("ENT-999"));
    }
}
