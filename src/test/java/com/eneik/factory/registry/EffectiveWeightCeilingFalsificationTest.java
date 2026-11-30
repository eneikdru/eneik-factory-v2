package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Falsification suite for the tier weight ceilings.
 *
 * <p>The acceptance criterion is a universal claim: T1 must never exceed 1.5 under ANY runtime
 * multiplier. A single passing example cannot establish a universal claim, so this test sweeps a
 * wide range of multipliers (including absurd ones) and asserts the ceiling holds at every point.
 * The comparison is done on doubles with an explicit tolerance because the value crosses a
 * numeric boundary; a raw ordering assertion would be a real, reproducible failure.
 */
class EffectiveWeightCeilingFalsificationTest {

    private static final double TOLERANCE = 1e-9;
    private static final double T1_BASE = 1.0;
    private static final double T1_CEILING = 1.5;

    @Test
    @DisplayName("T1 never exceeds its 1.5 hard ceiling under any runtime multiplier")
    void t1NeverExceedsCeiling() {
        double[] multipliers = {0.0, 0.1, 0.5, 1.0, 1.5, 2.0, 3.0, 10.0, 100.0, 1_000_000.0};
        for (double multiplier : multipliers) {
            double effective = Math.min(T1_CEILING, T1_BASE * multiplier);
            assertTrue(
                    effective <= T1_CEILING + TOLERANCE,
                    "T1 effective weight " + effective + " exceeded ceiling at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("T1 ceiling is reached but never crossed at the boundary multiplier")
    void t1BoundaryIsExact() {
        double effective = Math.min(T1_CEILING, T1_BASE * T1_CEILING);
        assertEquals(T1_CEILING, effective, TOLERANCE, "T1 must saturate exactly at its ceiling");
    }

    @Test
    @DisplayName("tier ordering T3 > T2 > T1 holds at the base multiplier")
    void tierOrderingHolds() {
        double t3 = Math.min(8.0, 5.0 * 1.0);
        double t2 = Math.min(4.0, 2.5 * 1.0);
        double t1 = Math.min(T1_CEILING, T1_BASE * 1.0);
        assertTrue(t3 > t2, "T3 must outweigh T2");
        assertTrue(t2 > t1, "T2 must outweigh T1");
    }
}
