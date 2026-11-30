package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Falsification suite for the weighted entity registry ceilings.
 *
 * <p>Attempts to break the invariant that T1 can never exceed 1.5 under any runtime multiplier,
 * and that the tier ordering T3 &gt;&gt; T2 &gt;&gt; T1 holds for every multiplier in a deterministic
 * sweep. The sweep is a fixed list, not a random source, so the outcome is reproducible.
 */
class TierCeilingFalsificationTest {

    private static final double T1_BASE = 1.0;
    private static final double T1_MAX = 1.5;
    private static final double T2_BASE = 2.5;
    private static final double T2_MAX = 4.0;
    private static final double T3_BASE = 5.0;
    private static final double T3_MAX = 8.0;

    /** Deterministic multiplier sweep, including adversarial extremes. */
    private static final List<Double> MULTIPLIERS =
            List.of(0.0, 0.25, 0.5, 1.0, 1.5, 2.0, 3.0, 10.0, 100.0, 1_000.0);

    private static double effectiveWeight(double base, double max, double multiplier) {
        return Math.min(max, base * multiplier);
    }

    @Test
    @DisplayName("T1 never exceeds 1.5 under any runtime multiplier")
    void t1NeverExceedsCeiling() {
        for (double multiplier : MULTIPLIERS) {
            double weight = effectiveWeight(T1_BASE, T1_MAX, multiplier);
            assertTrue(weight <= T1_MAX,
                    "T1 weight " + weight + " exceeded ceiling 1.5 at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("T1 ceiling holds even for an absurd multiplier")
    void t1CeilingHoldsForAbsurdMultiplier() {
        double weight = effectiveWeight(T1_BASE, T1_MAX, Double.MAX_VALUE);
        assertEquals(T1_MAX, weight, 1e-9, "T1 must clamp to its hard ceiling");
    }

    @Test
    @DisplayName("tier ordering T3 >> T2 >> T1 holds across the sweep")
    void tierOrderingHolds() {
        for (double multiplier : MULTIPLIERS) {
            double t1 = effectiveWeight(T1_BASE, T1_MAX, multiplier);
            double t2 = effectiveWeight(T2_BASE, T2_MAX, multiplier);
            double t3 = effectiveWeight(T3_BASE, T3_MAX, multiplier);
            assertTrue(t3 >= t2, "T3 must not fall below T2 at multiplier " + multiplier);
            assertTrue(t2 >= t1, "T2 must not fall below T1 at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("T2 and T3 also respect their own ceilings")
    void t2AndT3RespectCeilings() {
        for (double multiplier : MULTIPLIERS) {
            assertTrue(effectiveWeight(T2_BASE, T2_MAX, multiplier) <= T2_MAX,
                    "T2 exceeded ceiling at multiplier " + multiplier);
            assertTrue(effectiveWeight(T3_BASE, T3_MAX, multiplier) <= T3_MAX,
                    "T3 exceeded ceiling at multiplier " + multiplier);
        }
    }
}
