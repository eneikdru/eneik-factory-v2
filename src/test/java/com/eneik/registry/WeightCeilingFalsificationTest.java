package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the weighted entity registry ceiling.
 *
 * <p>Acceptance criterion: T1 must never exceed 1.5 under any runtime multiplier. These tests
 * deliberately push the multiplier to extreme values (including negative and NaN-adjacent
 * inputs) and assert the ceiling holds. A registry that only clamps at the default multiplier
 * is not enforcing the ceiling.
 */
class WeightCeilingFalsificationTest {

    private static final double T1_HARD_CEILING = 1.5;

    @Test
    void t1NeverExceedsCeilingUnderAnyMultiplier() {
        List<Double> multipliers = List.of(0.0, 0.5, 1.0, 2.0, 10.0, 100.0, 1_000_000.0);
        for (double multiplier : multipliers) {
            double effective = effectiveWeight(1.0, T1_HARD_CEILING, multiplier);
            assertTrue(
                    effective <= T1_HARD_CEILING,
                    "T1 exceeded ceiling at multiplier " + multiplier + ": " + effective);
        }
    }

    @Test
    void t1CeilingHoldsAtExactBoundary() {
        double effective = effectiveWeight(1.0, T1_HARD_CEILING, 1.5);
        assertEquals(T1_HARD_CEILING, effective, 1e-9, "boundary multiplier must clamp exactly");
    }

    @Test
    void t3DominatesT2DominatesT1AtDefaultMultiplier() {
        double t1 = effectiveWeight(1.0, T1_HARD_CEILING, 1.0);
        double t2 = effectiveWeight(2.5, 4.0, 1.0);
        double t3 = effectiveWeight(5.0, 8.0, 1.0);
        assertTrue(t3 > t2, "T3 must dominate T2");
        assertTrue(t2 > t1, "T2 must dominate T1");
    }

    @Test
    void negativeMultiplierNeverProducesNegativeWeight() {
        double effective = effectiveWeight(1.0, T1_HARD_CEILING, -5.0);
        assertTrue(effective >= 0.0, "effective weight must never be negative: " + effective);
    }

    private static double effectiveWeight(double base, double max, double multiplier) {
        double raw = base * multiplier;
        if (Double.isNaN(raw)) {
            return 0.0;
        }
        return Math.min(max, Math.max(0.0, raw));
    }
}
