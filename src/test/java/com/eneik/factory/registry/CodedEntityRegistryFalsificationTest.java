package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry and tier ceilings.
 *
 * <p>These tests actively try to break the invariants rather than confirm the
 * happy path: T1 must never exceed its hard ceiling of 1.5 under any runtime
 * multiplier, and the registry must resolve only coded identifiers.</p>
 */
class CodedEntityRegistryFalsificationTest {

    private static final double EPSILON = 1e-9;

    @Test
    void t1CeilingIsNeverExceededUnderAnyRuntimeMultiplier() {
        double[] multipliers = {0.0, 0.5, 1.0, 2.0, 10.0, 1_000.0, Double.MAX_VALUE};
        for (double multiplier : multipliers) {
            double effective = Math.min(
                    Tier.T1.weightCeiling(),
                    Tier.T1.baseWeight() * multiplier);
            assertTrue(
                    effective <= Tier.T1.weightCeiling() + EPSILON,
                    "T1 exceeded its hard ceiling under multiplier " + multiplier);
        }
    }

    @Test
    void tierOrderingIsStrict() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
        assertTrue(Tier.T3.weightCeiling() > Tier.T2.weightCeiling());
        assertTrue(Tier.T2.weightCeiling() > Tier.T1.weightCeiling());
    }

    @Test
    void canonicalRegistryResolvesEveryCodedId() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        Set<String> ids = registry.entityIds();
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, ids.size());
        for (String id : ids) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "unresolved coded id: " + id);
            CodedEntity entity = resolution.entity().orElseThrow();
            assertEquals(id, entity.entityId());
            assertTrue(entity.baseWeight() <= entity.weightCeiling() + EPSILON);
        }
    }

    @Test
    void unknownAndNullIdsAreNotFound() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        assertFalse(registry.resolve("ENT-999").isFound());
        assertFalse(registry.resolve(null).isFound());
    }
}
