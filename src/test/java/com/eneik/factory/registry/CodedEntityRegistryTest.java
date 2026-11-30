package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry.
 *
 * <p>These tests try to break the registry rather than confirm it: unknown ids
 * must not resolve, tier ceilings must hold for every entity, and the coded id
 * space must be exactly ENT-001..ENT-086 with no real-name surface.</p>
 */
class CodedEntityRegistryTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void resolvesEveryCodedIdFromEnt001ToEnt086() {
        Set<String> ids = registry.entityIds();
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, ids.size());
        for (int i = 1; i <= CodedEntityRegistry.ENTITY_COUNT; i++) {
            String id = String.format("ENT-%03d", i);
            assertTrue(ids.contains(id), "missing coded id " + id);
            assertTrue(registry.resolve(id).isFound(), "unresolvable coded id " + id);
        }
    }

    @Test
    void unknownAndNullIdsResolveToNotFoundWithoutThrowing() {
        assertFalse(registry.resolve("ENT-087").isFound());
        assertFalse(registry.resolve("ENT-000").isFound());
        assertFalse(registry.resolve("not-a-code").isFound());
        assertFalse(registry.resolve(null).isFound());
    }

    @Test
    void t1NeverExceedsItsHardCeilingOfOnePointFive() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(
                        entity.baseWeight() <= 1.5,
                        "T1 base weight above ceiling for " + id + ": " + entity.baseWeight());
                assertTrue(
                        entity.weightCeiling() <= 1.5,
                        "T1 weight ceiling above 1.5 for " + id + ": " + entity.weightCeiling());
            }
        }
    }

    @Test
    void tierOrderingHoldsT3OutranksT2OutranksT1() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
        assertTrue(Tier.T3.weightCeiling() > Tier.T2.weightCeiling());
        assertTrue(Tier.T2.weightCeiling() > Tier.T1.weightCeiling());
    }

    @Test
    void everyEntityCarriesASlotAndItsTierCeiling() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            assertTrue(entity.slotId().startsWith("SLOT-"), "bad slot for " + id);
            assertEquals(entity.tier().weightCeiling(), entity.weightCeiling(), 0.0);
            assertEquals(entity.tier().baseWeight(), entity.baseWeight(), 0.0);
        }
    }
}
