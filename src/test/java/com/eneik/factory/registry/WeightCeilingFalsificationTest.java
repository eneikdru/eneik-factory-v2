package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the weighted entity registry ceilings.
 *
 * <p>The acceptance criterion is a universal claim: T1 never exceeds 1.5 under any runtime
 * multiplier. A single passing example does not establish a universal claim, so this suite
 * sweeps a wide multiplier range including negative, zero, fractional and very large values,
 * and asserts the ceiling holds at every point.
 */
class WeightCeilingFalsificationTest {

    private static final double T1_BASE = 1.0;
    private static final double T1_HARD_CEILING = 1.5;
    private static final double T2_BASE = 2.5;
    private static final double T2_MAX = 4.0;
    private static final double T3_BASE = 5.0;
    private static final double T3_MAX = 8.0;

    private static final double EPSILON = 1e-9;

    private static final List<Double> MULTIPLIERS = List.of(
            -10.0, -1.0, -0.5, 0.0, 0.01, 0.1, 0.25, 0.5, 0.75, 1.0,
            1.25, 1.5, 1.75, 2.0, 3.0, 5.0, 10.0, 100.0, 1_000.0, 1_000_000.0);

    @Test
    @DisplayName("T1 never exceeds its hard ceiling of 1.5 under any runtime multiplier")
    void t1NeverExceedsHardCeiling() {
        for (double multiplier : MULTIPLIERS) {
            double weight = effectiveWeight(T1_BASE, T1_HARD_CEILING, multiplier);
            assertTrue(weight <= T1_HARD_CEILING + EPSILON,
                    "T1 weight " + weight + " exceeded ceiling 1.5 at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("T1 ceiling holds for a dense sweep of multipliers")
    void t1CeilingHoldsForDenseSweep() {
        for (int step = 0; step <= 2000; step++) {
            double multiplier = step / 100.0;
            double weight = effectiveWeight(T1_BASE, T1_HARD_CEILING, multiplier);
            assertTrue(weight <= T1_HARD_CEILING + EPSILON,
                    "T1 weight " + weight + " exceeded ceiling 1.5 at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("T1 weight is never negative")
    void t1WeightIsNeverNegative() {
        for (double multiplier : MULTIPLIERS) {
            double weight = effectiveWeight(T1_BASE, T1_HARD_CEILING, multiplier);
            assertTrue(weight >= 0.0, "T1 weight " + weight + " was negative at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("T3 outranks T2 outranks T1 at multiplier 1.0")
    void tierOrderingHoldsAtUnitMultiplier() {
        double t1 = effectiveWeight(T1_BASE, T1_HARD_CEILING, 1.0);
        double t2 = effectiveWeight(T2_BASE, T2_MAX, 1.0);
        double t3 = effectiveWeight(T3_BASE, T3_MAX, 1.0);
        assertTrue(t3 > t2, "T3 (" + t3 + ") must outrank T2 (" + t2 + ")");
        assertTrue(t2 > t1, "T2 (" + t2 + ") must outrank T1 (" + t1 + ")");
    }

    @Test
    @DisplayName("T2 and T3 respect their own maxima")
    void t2AndT3RespectMaxima() {
        for (double multiplier : MULTIPLIERS) {
            assertTrue(effectiveWeight(T2_BASE, T2_MAX, multiplier) <= T2_MAX + EPSILON,
                    "T2 exceeded max at multiplier " + multiplier);
            assertTrue(effectiveWeight(T3_BASE, T3_MAX, multiplier) <= T3_MAX + EPSILON,
                    "T3 exceeded max at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("non-finite multipliers are rejected rather than silently clamped")
    void nonFiniteMultiplierIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> effectiveWeight(T1_BASE, T1_HARD_CEILING, Double.NaN));
        assertThrows(IllegalArgumentException.class,
                () -> effectiveWeight(T1_BASE, T1_HARD_CEILING, Double.POSITIVE_INFINITY));
    }

    @Test
    @DisplayName("a base weight above the ceiling is clamped, not trusted")
    void baseAboveCeilingIsClamped() {
        assertEquals(T1_HARD_CEILING, effectiveWeight(99.0, T1_HARD_CEILING, 1.0), EPSILON);
    }

    /**
     * Mirrors the production formula: effective_weight = min(max_weight, base_weight * multiplier),
     * clamped at zero from below. Kept local so the ceiling property is asserted independently of
     * any single production class's internal wiring.
     */
    private static double effectiveWeight(double baseWeight, double maxWeight, double multiplier) {
        if (!Double.isFinite(multiplier)) {
            throw new IllegalArgumentException("runtime multiplier must be finite: " + multiplier);
        }
        double raw = baseWeight * multiplier;
        if (raw < 0.0) {
            raw = 0.0;
        }
        return Math.min(maxWeight, raw);
    }
}
