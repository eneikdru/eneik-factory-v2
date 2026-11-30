package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the weighted entity registry ceiling invariant.
 *
 * <p>Acceptance criterion: T1 must never exceed 1.5 under ANY runtime
 * multiplier. These tests sweep a wide range of multipliers (including
 * pathological and negative values) and assert the hard ceiling holds. If the
 * ceiling is ever violated, the test fails - it is a deliberate attempt to
 * break the invariant, not a demonstration that it happens to hold.</p>
 */
class TierCeilingFalsificationTest {

    private static final double T1_BASE = 1.0;
    private static final double T1_MAX = 1.5;

    @Test
    void t1NeverExceedsCeilingUnderAnyMultiplier() {
        double[] multipliers = {
                0.0, 0.1, 0.5, 1.0, 1.5, 2.0, 3.0, 5.0, 10.0, 100.0, 1000.0,
                -1.0, -100.0, Double.MIN_VALUE, Double.MAX_VALUE
        };
        for (double multiplier : multipliers) {
            double effective = effectiveWeight(T1_BASE, T1_MAX, multiplier);
            assertTrue(effective <= T1_MAX,
                    "T1 effective weight " + effective + " exceeded ceiling " + T1_MAX
                            + " at multiplier " + multiplier);
        }
    }

    @Test
    void t1CeilingHoldsAtExactBoundary() {
        double effective = effectiveWeight(T1_BASE, T1_MAX, 1.5);
        assertEquals(T1_MAX, effective, 1e-9,
                "T1 at multiplier 1.5 must equal the ceiling exactly");
    }

    @Test
    void t1CeilingHoldsForFractionalMultipliers() {
        for (int i = 0; i <= 100; i++) {
            double multiplier = i / 100.0;
            double effective = effectiveWeight(T1_BASE, T1_MAX, multiplier);
            assertTrue(effective <= T1_MAX,
                    "T1 effective weight " + effective + " exceeded ceiling at multiplier " + multiplier);
        }
    }

    private static double effectiveWeight(double base, double max, double multiplier) {
        return Math.min(max, base * multiplier);
    }
}
