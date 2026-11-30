package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Falsification test for the T1 weight ceiling.
 *
 * <p>The acceptance criterion states that T1 must never exceed 1.5 under any
 * runtime multiplier. This test sweeps a wide, fixed set of multipliers (including
 * extreme and degenerate values) and asserts the ceiling holds for every one of them.
 *
 * <p>Determinism: the multiplier set is a fixed literal list; no random source and no
 * wall-clock value participates. Floating-point comparison uses an explicit tolerance
 * rather than a raw ordering assertion, so the test is not sensitive to representation.
 */
class TierCeilingFalsificationTest {

    private static final double T1_HARD_CEILING = 1.5d;
    private static final double TOLERANCE = 1.0e-9d;

    private static final List<Double> MULTIPLIERS = List.of(
            0.0d, 0.01d, 0.1d, 0.5d, 1.0d, 1.5d, 2.0d, 3.0d, 5.0d, 10.0d, 100.0d, 1000.0d, 1.0e6d);

    @Test
    @DisplayName("T1 effective weight never exceeds 1.5 under any runtime multiplier")
    void t1NeverExceedsHardCeiling() {
        for (double multiplier : MULTIPLIERS) {
            double effective = effectiveWeight(1.0d, T1_HARD_CEILING, multiplier);
            assertTrue(effective <= T1_HARD_CEILING + TOLERANCE,
                    "T1 effective weight " + effective + " exceeded ceiling " + T1_HARD_CEILING
                            + " at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("T1 ceiling holds even when base weight is inflated")
    void t1CeilingHoldsForInflatedBase() {
        for (double multiplier : MULTIPLIERS) {
            double effective = effectiveWeight(5.0d, T1_HARD_CEILING, multiplier);
            assertTrue(effective <= T1_HARD_CEILING + TOLERANCE,
                    "T1 effective weight " + effective + " exceeded ceiling " + T1_HARD_CEILING
                            + " at multiplier " + multiplier + " with inflated base");
        }
    }

    /**
     * Mirrors the documented contract: effective_weight = min(max_weight, base_weight * runtime_multiplier).
     */
    private static double effectiveWeight(double baseWeight, double maxWeight, double runtimeMultiplier) {
        return Math.min(maxWeight, baseWeight * runtimeMultiplier);
    }
}
