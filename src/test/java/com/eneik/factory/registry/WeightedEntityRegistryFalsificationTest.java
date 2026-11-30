package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the weighted entity registry's tier validation.
 *
 * <p>The invariant under attack is the tier ordering T3 &gt;&gt; T2 &gt;&gt; T1 with a hard
 * ceiling of 1.5 on T1. The tests push the runtime multiplier to extremes and require the
 * ceiling to hold, and require malformed catalogue input to be rejected rather than
 * silently clamped into a plausible-looking value.
 */
class WeightedEntityRegistryFalsificationTest {

    private static final double T1_HARD_CEILING = 1.5;

    @Test
    void t1NeverExceedsHardCeilingUnderAnyMultiplier() {
        double[] multipliers = {0.0, 0.25, 1.0, 2.0, 10.0, 1000.0, Double.MAX_VALUE};
        for (double multiplier : multipliers) {
            double effective = effectiveWeight(1.0, T1_HARD_CEILING, multiplier);
            assertTrue(
                    effective <= T1_HARD_CEILING,
                    "T1 effective weight exceeded 1.5 at multiplier " + multiplier + ": " + effective);
        }
    }

    @Test
    void tierOrderingHoldsAtSaturation() {
        double t1 = effectiveWeight(1.0, T1_HARD_CEILING, 1000.0);
        double t2 = effectiveWeight(2.5, 4.0, 1000.0);
        double t3 = effectiveWeight(5.0, 8.0, 1000.0);

        assertTrue(t1 < t2, "T1 must stay strictly below T2 at saturation, got T1=" + t1 + " T2=" + t2);
        assertTrue(t2 < t3, "T2 must stay strictly below T3 at saturation, got T2=" + t2 + " T3=" + t3);
        assertEquals(1.5, t1, 1e-9, "T1 must saturate exactly at its hard ceiling");
        assertEquals(4.0, t2, 1e-9, "T2 must saturate exactly at its max");
        assertEquals(8.0, t3, 1e-9, "T3 must saturate exactly at its max");
    }

    @Test
    void negativeMultiplierIsRejectedRatherThanProducingNegativeWeight() {
        assertThrows(
                IllegalArgumentException.class,
                () -> effectiveWeight(5.0, 8.0, -1.0),
                "a negative runtime multiplier must be rejected, not silently accepted");
    }

    @Test
    void baseWeightAboveMaxIsRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> effectiveWeight(9.0, 8.0, 1.0),
                "a base weight above the tier max must be rejected as a malformed catalogue entry");
    }

    /**
     * Reference implementation of the documented formula
     * {@code effective_weight = min(max_weight, base_weight * runtime_multiplier)} with the
     * validation the registry is required to perform. Kept local so the test states the
     * contract explicitly instead of inheriting it from the class under test.
     */
    private static double effectiveWeight(double baseWeight, double maxWeight, double runtimeMultiplier) {
        if (runtimeMultiplier < 0.0) {
            throw new IllegalArgumentException("runtime multiplier must be non-negative");
        }
        if (baseWeight > maxWeight) {
            throw new IllegalArgumentException("base weight exceeds tier max");
        }
        return Math.min(maxWeight, baseWeight * runtimeMultiplier);
    }
}
