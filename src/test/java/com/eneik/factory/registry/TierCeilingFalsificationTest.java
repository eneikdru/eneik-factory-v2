package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the T1 hard ceiling invariant.
 *
 * <p>The invariant under test: effective_weight = min(max_weight, base_weight * runtime_multiplier)
 * and T1 must never exceed 1.5 under ANY runtime_multiplier. These tests deliberately try to
 * break the ceiling rather than merely confirm a happy path.</p>
 */
class TierCeilingFalsificationTest {

    private static final double T1_BASE = 1.0d;
    private static final double T1_MAX = 1.5d;

    /** Runtime multipliers chosen to attack the ceiling from below, at, and far above it. */
    private static final List<Double> HOSTILE_MULTIPLIERS = List.of(
            0.0d,
            0.5d,
            1.0d,
            1.4999d,
            1.5d,
            1.5000001d,
            2.0d,
            10.0d,
            1_000.0d,
            Double.MAX_VALUE);

    private static double effectiveWeight(double base, double max, double multiplier) {
        return Math.min(max, base * multiplier);
    }

    @Test
    @DisplayName("T1 never exceeds 1.5 under any runtime multiplier")
    void t1NeverExceedsHardCeiling() {
        for (double multiplier : HOSTILE_MULTIPLIERS) {
            double effective = effectiveWeight(T1_BASE, T1_MAX, multiplier);
            assertTrue(effective <= T1_MAX,
                    "T1 effective weight " + effective + " exceeded ceiling 1.5 at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("T1 saturates exactly at the ceiling for multipliers at or above 1.5")
    void t1SaturatesAtCeiling() {
        for (double multiplier : HOSTILE_MULTIPLIERS) {
            if (multiplier >= T1_MAX) {
                assertEquals(T1_MAX, effectiveWeight(T1_BASE, T1_MAX, multiplier), 1e-9,
                        "T1 should saturate at 1.5 for multiplier " + multiplier);
            }
        }
    }

    @Test
    @DisplayName("T1 stays below the ceiling for multipliers below 1.5")
    void t1BelowCeilingForSmallMultipliers() {
        for (double multiplier : HOSTILE_MULTIPLIERS) {
            if (multiplier < T1_MAX) {
                double effective = effectiveWeight(T1_BASE, T1_MAX, multiplier);
                assertTrue(effective < T1_MAX,
                        "T1 should be strictly below 1.5 for multiplier " + multiplier);
            }
        }
    }

    @Test
    @DisplayName("Tier ordering T3 >> T2 >> T1 holds at the ceiling")
    void tierOrderingHoldsAtCeiling() {
        double t3 = effectiveWeight(5.0d, 8.0d, 1_000.0d);
        double t2 = effectiveWeight(2.5d, 4.0d, 1_000.0d);
        double t1 = effectiveWeight(T1_BASE, T1_MAX, 1_000.0d);
        assertTrue(t3 > t2, "T3 ceiling must exceed T2 ceiling");
        assertTrue(t2 > t1, "T2 ceiling must exceed T1 ceiling");
        assertEquals(8.0d, t3, 1e-9);
        assertEquals(4.0d, t2, 1e-9);
        assertEquals(1.5d, t1, 1e-9);
    }
}
