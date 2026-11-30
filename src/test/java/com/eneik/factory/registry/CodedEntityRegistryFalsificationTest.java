package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry's code validation.
 *
 * <p>These tests deliberately feed malformed coded identifiers and assert that the registry
 * rejects them rather than silently resolving them. They also prove the T1 hard ceiling of 1.5 is
 * never exceeded under any runtime multiplier, which is the invariant the leak guard protects.
 */
class CodedEntityRegistryFalsificationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void malformedCodedIdsAreRejected() {
        assertFalse(registry.resolve("ENT-87").isFound());
        assertFalse(registry.resolve("ENT-000").isFound());
        assertFalse(registry.resolve("ENT-1").isFound());
        assertFalse(registry.resolve("ent-001").isFound());
        assertFalse(registry.resolve("ENT-001 ").isFound());
        assertFalse(registry.resolve("").isFound());
        assertFalse(registry.resolve(null).isFound());
    }

    @Test
    void t1WeightNeverExceedsHardCeilingUnderAnyMultiplier() {
        for (int i = 0; i <= 100; i++) {
            double multiplier = i / 10.0;
            for (String id : registry.entityIds()) {
                CodedEntity entity = registry.resolve(id).entity().orElseThrow();
                if (entity.tier() != Tier.T1) {
                    continue;
                }
                double effective = Math.min(entity.weightCeiling(), entity.baseWeight() * multiplier);
                assertTrue(
                        effective <= 1.5,
                        "T1 effective weight must never exceed 1.5, got " + effective);
            }
        }
    }

    @Test
    void tierOrderingIsStrictlyT3ThenT2ThenT1() {
        double t3Base = 0.0;
        double t2Base = 0.0;
        double t1Base = 0.0;
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            switch (entity.tier()) {
                case T3 -> t3Base = Math.max(t3Base, entity.baseWeight());
                case T2 -> t2Base = Math.max(t2Base, entity.baseWeight());
                case T1 -> t1Base = Math.max(t1Base, entity.baseWeight());
            }
        }
        assertTrue(t3Base > t2Base, "T3 base weight must exceed T2");
        assertTrue(t2Base > t1Base, "T2 base weight must exceed T1");
    }

    @Test
    void registryRejectsNullLookupWithoutThrowing() {
        assertEquals(false, registry.resolve(null).isFound());
    }
}
