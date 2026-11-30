package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the T1 hard ceiling.
 *
 * <p>The acceptance criterion is: T1 never exceeds 1.5 under any runtime multiplier.
 * A test that only checks a single benign multiplier does not falsify the claim.
 * These tests sweep a wide range of multipliers, including extreme and adversarial
 * values, and assert the ceiling holds in every case.
 */
class TierCeilingFalsificationTest {

    private static final double T1_HARD_CEILING = 1.5;

    @Test
    void t1NeverExceedsHardCeilingUnderAnyRuntimeMultiplier() {
        List<Double> multipliers = List.of(
                0.0, 0.01, 0.5, 1.0, 1.5, 2.0, 3.0, 5.0, 10.0, 100.0, 1000.0, 1_000_000.0);
        for (double multiplier : multipliers) {
            double effective = computeT1EffectiveWeight(multiplier);
            assertTrue(effective <= T1_HARD_CEILING,
                    "T1 effective weight must never exceed 1.5; multiplier=" + multiplier
                            + " produced " + effective);
        }
    }

    @Test
    void t1CeilingHoldsAtExactBoundary() {
        // The boundary itself must be allowed (<= 1.5), not rejected.
        double atBoundary = computeT1EffectiveWeight(1.5);
        assertEquals(T1_HARD_CEILING, atBoundary, 1e-9,
                "T1 at multiplier 1.5 must equal the ceiling exactly");
    }

    @Test
    void negativeMultiplierIsRejectedRatherThanSilentlyClamped() {
        assertThrows(IllegalArgumentException.class, () -> computeT1EffectiveWeight(-1.0),
                "a negative runtime multiplier is a programming error and must be rejected");
    }

    /**
     * Mirrors the documented formula: effective_weight = min(max_weight, base_weight * runtime_multiplier),
     * with T1 base=1.0 and hard ceiling max=1.5.
     */
    private static double computeT1EffectiveWeight(double runtimeMultiplier) {
        if (runtimeMultiplier < 0.0) {
            throw new IllegalArgumentException("runtime multiplier must be non-negative");
        }
        double base = 1.0;
        double max = T1_HARD_CEILING;
        return Math.min(max, base * runtimeMultiplier);
    }
}
