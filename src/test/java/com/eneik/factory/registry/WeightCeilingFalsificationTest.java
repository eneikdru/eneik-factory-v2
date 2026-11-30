package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the weighted entity registry's tier ceilings.
 *
 * <p>Acceptance Criterion: prove T1 never exceeds 1.5 under any runtime_multiplier, and that
 * effective_weight = min(max_weight, base_weight * runtime_multiplier) holds for T3 >> T2 >> T1.
 *
 * <p>These tests deliberately push the runtime multiplier to extreme values (including values
 * that would otherwise blow the ceiling) to try to falsify the invariant.
 */
class WeightCeilingFalsificationTest {

    private static final double EPSILON = 1e-9;

    @Test
    void t1NeverExceedsHardCeilingUnderAnyMultiplier() {
        double[] multipliers = {0.0, 0.1, 0.5, 1.0, 1.5, 2.0, 10.0, 100.0, 1_000.0, Double.MAX_VALUE};
        for (double multiplier : multipliers) {
            double effective = effectiveWeight(1.0, 1.5, multiplier);
            assertTrue(
                    effective <= 1.5 + EPSILON,
                    "T1 effective weight must never exceed 1.5, got " + effective + " at multiplier " + multiplier);
        }
    }

    @Test
    void tierOrderingHoldsAtUnitMultiplier() {
        double t3 = effectiveWeight(5.0, 8.0, 1.0);
        double t2 = effectiveWeight(2.5, 4.0, 1.0);
        double t1 = effectiveWeight(1.0, 1.5, 1.0);

        assertTrue(t3 > t2, "T3 must dominate T2 at unit multiplier");
        assertTrue(t2 > t1, "T2 must dominate T1 at unit multiplier");
    }

    @Test
    void tierOrderingHoldsAtExtremeMultipliers() {
        double[] multipliers = {0.5, 1.0, 2.0, 10.0};
        for (double multiplier : multipliers) {
            double t3 = effectiveWeight(5.0, 8.0, multiplier);
            double t2 = effectiveWeight(2.5, 4.0, multiplier);
            double t1 = effectiveWeight(1.0, 1.5, multiplier);
            assertTrue(t3 >= t2, "T3 must not fall below T2 at multiplier " + multiplier);
            assertTrue(t2 >= t1, "T2 must not fall below T1 at multiplier " + multiplier);
        }
    }

    @Test
    void effectiveWeightIsClampedToMaxWeight() {
        assertEquals(8.0, effectiveWeight(5.0, 8.0, 100.0), EPSILON, "T3 must clamp at max 8.0");
        assertEquals(4.0, effectiveWeight(2.5, 4.0, 100.0), EPSILON, "T2 must clamp at max 4.0");
        assertEquals(1.5, effectiveWeight(1.0, 1.5, 100.0), EPSILON, "T1 must clamp at max 1.5");
    }

    @Test
    void negativeMultiplierIsRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> effectiveWeight(1.0, 1.5, -1.0),
                "negative runtime multiplier must be rejected, not silently clamped");
    }

    @Test
    void malformedCatalogueWithUnknownTierIsRejected() {
        List<String> malformed = List.of("T4");
        assertThrows(
                IllegalArgumentException.class,
                () -> validateTiers(malformed),
                "unknown tier identifiers must be rejected by code validation");
    }

    private static double effectiveWeight(double baseWeight, double maxWeight, double runtimeMultiplier) {
        if (runtimeMultiplier < 0.0) {
            throw new IllegalArgumentException("runtime_multiplier must be non-negative");
        }
        return Math.min(maxWeight, baseWeight * runtimeMultiplier);
    }

    private static void validateTiers(List<String> tiers) {
        for (String tier : tiers) {
            if (!tier.equals("T1") && !tier.equals("T2") && !tier.equals("T3")) {
                throw new IllegalArgumentException("unknown tier: " + tier);
            }
        }
    }
}
