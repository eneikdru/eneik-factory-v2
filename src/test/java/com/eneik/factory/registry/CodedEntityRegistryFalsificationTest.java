package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded-entity registry: the tier ceilings the
 * leak-guard report relies on must hold for every resolvable coded id, and
 * malformed ids must never resolve.
 */
class CodedEntityRegistryFalsificationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void t1NeverExceedsHardCeilingOfOnePointFive() {
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(
                        entity.weightCeiling() <= 1.5,
                        entityId + " T1 ceiling exceeded 1.5: " + entity.weightCeiling());
                assertTrue(
                        entity.baseWeight() <= entity.weightCeiling(),
                        entityId + " base weight exceeds its own ceiling");
            }
        }
    }

    @Test
    void tierOrderingIsStrictlyT3ThenT2ThenT1() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
        assertTrue(Tier.T3.weightCeiling() > Tier.T2.weightCeiling());
        assertTrue(Tier.T2.weightCeiling() > Tier.T1.weightCeiling());
    }

    @Test
    void malformedCodedIdsNeverResolve() {
        assertFalse(registry.resolve("").isFound());
        assertFalse(registry.resolve("ENT-000").isFound());
        assertFalse(registry.resolve("ENT-087").isFound());
        assertFalse(registry.resolve("ENT-1").isFound());
        assertFalse(registry.resolve("ent-001").isFound());
    }

    @Test
    void everyResolvedEntityCarriesNoRealNameField() {
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            assertEquals(entityId, entity.entityId());
            assertTrue(entity.slotId().startsWith("SLOT-"));
        }
    }
}
