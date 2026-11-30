package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry.
 *
 * <p>These tests try to break the registry's two load-bearing invariants:
 * (1) the coded id is the only identifier and no real-name surface exists,
 * (2) tier ceilings are hard and T1 can never exceed 1.5.</p>
 */
class CodedEntityRegistryTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void canonicalRegistryExposesExactlyEightySixCodedEntities() {
        Set<String> ids = registry.entityIds();
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, ids.size());
        assertEquals(86, ids.size());
        assertTrue(ids.contains("ENT-001"));
        assertTrue(ids.contains("ENT-086"));
        assertFalse(ids.contains("ENT-087"));
    }

    @Test
    void everyEntityResolvesToACodedSlotWithinTheThirteenSlotSpace() {
        for (String id : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "expected " + id + " to resolve");
            CodedEntity entity = resolution.entity().orElseThrow();
            assertEquals(id, entity.entityId());
            assertTrue(
                    entity.slotId().matches("SLOT-0[0-9]|SLOT-1[0-2]"),
                    "slot out of range: " + entity.slotId());
        }
    }

    @Test
    void t1CeilingIsNeverExceededByAnyResolvedEntity() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(
                        entity.weightCeiling() <= 1.5,
                        "T1 ceiling breached for " + id + ": " + entity.weightCeiling());
                assertTrue(
                        entity.baseWeight() <= entity.weightCeiling(),
                        "base weight above ceiling for " + id);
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
    void unknownAndNullIdsYieldNotFoundRatherThanThrowing() {
        assertFalse(registry.resolve("ENT-999").isFound());
        assertFalse(registry.resolve(null).isFound());
        assertFalse(registry.resolve("").isFound());
    }

    @Test
    void entityIdsViewIsImmutable() {
        Set<String> ids = registry.entityIds();
        try {
            ids.add("ENT-999");
        } catch (UnsupportedOperationException expected) {
            return;
        }
        throw new AssertionError("entityIds() must be unmodifiable");
    }
}
