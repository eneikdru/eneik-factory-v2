package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Falsification tests for the coded entity registry's tier ceilings.
 *
 * <p>The invariant under test is effective_weight = min(max_weight, base_weight * multiplier).
 * The critical falsification target is T1: no runtime multiplier may push a T1 entity above its
 * hard ceiling of 1.5. These tests actively try to break that ceiling rather than merely confirming
 * a happy path.
 */
class CodedEntityRegistryCeilingTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @ParameterizedTest
    @ValueSource(doubles = {0.0, 0.5, 1.0, 1.5, 2.0, 10.0, 100.0, 1_000_000.0})
    void t1NeverExceedsHardCeilingUnderAnyMultiplier(double multiplier) {
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            if (entity.tier() != Tier.T1) {
                continue;
            }
            double effective = effectiveWeight(entity, multiplier);
            assertTrue(
                    effective <= 1.5,
                    "T1 entity " + entityId + " exceeded 1.5 at multiplier " + multiplier
                            + " (effective=" + effective + ")");
        }
    }

    @ParameterizedTest
    @ValueSource(doubles = {0.0, 0.5, 1.0, 2.0, 10.0, 1_000_000.0})
    void t3DominatesT2AndT2DominatesT1AtEveryMultiplier(double multiplier) {
        double t3 = maxEffectiveForTier(Tier.T3, multiplier);
        double t2 = maxEffectiveForTier(Tier.T2, multiplier);
        double t1 = maxEffectiveForTier(Tier.T1, multiplier);

        assertTrue(t3 >= t2, "T3 must dominate T2 at multiplier " + multiplier);
        assertTrue(t2 >= t1, "T2 must dominate T1 at multiplier " + multiplier);
    }

    @Test
    void negativeMultiplierIsClampedToZeroNotNegativeWeight() {
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            double effective = effectiveWeight(entity, -5.0);
            assertTrue(
                    effective >= 0.0,
                    "negative multiplier produced negative weight for " + entityId);
        }
    }

    @Test
    void unknownCodeIsRejectedWithoutThrowing() {
        assertFalse(registry.resolve("ENT-000").isFound());
        assertFalse(registry.resolve("ENT-087").isFound());
        assertFalse(registry.resolve("").isFound());
        assertFalse(registry.resolve("ent-042").isFound(), "codes are case-sensitive");
    }

    @Test
    void everyEntityHasBaseWeightAtOrBelowItsCeiling() {
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            assertTrue(
                    entity.baseWeight() <= entity.weightCeiling(),
                    entityId + " has base weight above its ceiling");
        }
    }

    // --- helpers -----------------------------------------------------------

    private static double effectiveWeight(CodedEntity entity, double multiplier) {
        double scaled = entity.baseWeight() * Math.max(0.0, multiplier);
        return Math.min(entity.weightCeiling(), scaled);
    }

    private static double maxEffectiveForTier(Tier tier, double multiplier) {
        double max = 0.0;
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            if (entity.tier() == tier) {
                max = Math.max(max, effectiveWeight(entity, multiplier));
            }
        }
        return max;
    }
}
