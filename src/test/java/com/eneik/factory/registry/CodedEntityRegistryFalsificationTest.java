package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry.
 *
 * <p>These tests deliberately try to break the tier invariants rather than
 * merely confirming that a clean lookup works. The registry must never expose
 * a weight above the tier ceiling, and T1 must never exceed 1.5 regardless of
 * how the caller might try to scale it.</p>
 */
class CodedEntityRegistryFalsificationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void everyEntityWeightStaysWithinItsTierCeiling() {
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            assertTrue(
                    entity.baseWeight() <= entity.weightCeiling(),
                    "base weight exceeds ceiling for " + entityId);
            assertTrue(
                    entity.baseWeight() <= entity.tier().weightCeiling(),
                    "base weight exceeds tier ceiling for " + entityId);
        }
    }

    @Test
    void t1CeilingIsHardAtOnePointFive() {
        assertEquals(1.5, Tier.T1.weightCeiling(), 1e-9);
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(
                        entity.baseWeight() <= 1.5,
                        "T1 entity " + entityId + " exceeds hard ceiling 1.5");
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
    void registryExposesNoRealNameField() {
        // The coded id is the only identifier; there is no name accessor.
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            assertEquals(entityId, entity.entityId());
            assertTrue(entity.slotId().startsWith("SLOT-"));
        }
    }

    @Test
    void malformedCodedIdsAreRejectedWithoutException() {
        Set<String> malformed = Set.of("", "ENT-", "ENT-1", "ENT-0001", "ent-001", "ENT-087");
        for (String candidate : malformed) {
            assertFalse(
                    registry.resolve(candidate).isFound(),
                    "malformed id should not resolve: " + candidate);
        }
    }
}
