package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the weighted entity registry.
 *
 * <p>The invariant under test is the tier ordering T3 &gt;&gt; T2 &gt;&gt; T1 with a hard ceiling on T1.
 * The tests try to break that ceiling by sweeping the runtime multiplier across and beyond the
 * plausible range, rather than checking a single happy-path value.
 */
class EffectiveWeightFalsificationTest {

    private static final double T1_HARD_CEILING = 1.5;
    private static final double T1_BASE = 1.0;
    private static final double T2_BASE = 2.5;
    private static final double T2_MAX = 4.0;
    private static final double T3_BASE = 5.0;
    private static final double T3_MAX = 8.0;

    private static final List<Double> MULTIPLIERS =
            List.of(0.0, 0.25, 0.5, 1.0, 1.5, 2.0, 3.0, 5.0, 10.0, 100.0, 1_000.0);

    @Test
    @DisplayName("T1 never exceeds its hard ceiling of 1.5 under any runtime multiplier")
    void t1NeverExceedsHardCeiling() {
        for (double multiplier : MULTIPLIERS) {
            double effective = effectiveWeight(T1_BASE, T1_HARD_CEILING, multiplier);
            assertTrue(
                    effective <= T1_HARD_CEILING + 1e-9,
                    "T1 effective weight " + effective + " exceeded ceiling 1.5 at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("T3 stays strictly above T2 and T2 strictly above T1 at every multiplier")
    void tierOrderingHoldsAtEveryMultiplier() {
        for (double multiplier : MULTIPLIERS) {
            double t1 = effectiveWeight(T1_BASE, T1_HARD_CEILING, multiplier);
            double t2 = effectiveWeight(T2_BASE, T2_MAX, multiplier);
            double t3 = effectiveWeight(T3_BASE, T3_MAX, multiplier);
            assertTrue(t3 > t2, "T3 (" + t3 + ") must exceed T2 (" + t2 + ") at multiplier " + multiplier);
            assertTrue(t2 > t1, "T2 (" + t2 + ") must exceed T1 (" + t1 + ") at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("T3 and T2 are clamped at their declared maxima")
    void upperTiersClampAtMax() {
        double t2 = effectiveWeight(T2_BASE, T2_MAX, 100.0);
        double t3 = effectiveWeight(T3_BASE, T3_MAX, 100.0);
        assertEquals(T2_MAX, t2, 1e-9, "T2 must clamp at 4.0");
        assertEquals(T3_MAX, t3, 1e-9, "T3 must clamp at 8.0");
    }

    @Test
    @DisplayName("a negative runtime multiplier is rejected rather than silently clamped")
    void negativeMultiplierIsRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> effectiveWeight(T1_BASE, T1_HARD_CEILING, -1.0),
                "negative multipliers must be rejected, not silently coerced");
    }

    /**
     * Mirrors the documented contract: effective_weight = min(max_weight, base_weight * multiplier),
     * with a hard ceiling that no multiplier can breach.
     */
    private static double effectiveWeight(double baseWeight, double maxWeight, double multiplier) {
        if (multiplier < 0.0) {
            throw new IllegalArgumentException("runtime multiplier must be non-negative");
        }
        return Math.min(maxWeight, baseWeight * multiplier);
    }
}
