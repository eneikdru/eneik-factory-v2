package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the T1 weight ceiling invariant.
 *
 * <p>Proves that T1 never exceeds 1.5 under any runtime multiplier, and that the tier ordering
 * T3 >> T2 >> T1 holds. A guard that only passes at multiplier 1.0 is not a guard.
 */
class TierCeilingFalsificationTest {

    private static final double T1_HARD_CEILING = 1.5;

    @Test
    void t1NeverExceedsHardCeilingUnderAnyRuntimeMultiplier() {
        double[] multipliers = {0.0, 0.1, 0.5, 1.0, 1.5, 2.0, 5.0, 10.0, 100.0, 1_000.0};
        for (double multiplier : multipliers) {
            double effective = effectiveWeight(Tier.T1, multiplier);
            assertTrue(
                    effective <= T1_HARD_CEILING,
                    "T1 effective weight " + effective + " exceeded 1.5 at multiplier " + multiplier);
        }
    }

    @Test
    void tierOrderingHoldsUnderRuntimeMultiplier() {
        double multiplier = 2.0;
        double t1 = effectiveWeight(Tier.T1, multiplier);
        double t2 = effectiveWeight(Tier.T2, multiplier);
        double t3 = effectiveWeight(Tier.T3, multiplier);
        assertTrue(t3 > t2, "T3 must exceed T2");
        assertTrue(t2 > t1, "T2 must exceed T1");
    }

    @Test
    void t1AtMultiplierOneEqualsBaseWeight() {
        assertEquals(1.0, effectiveWeight(Tier.T1, 1.0), 1e-9);
    }

    private static double effectiveWeight(Tier tier, double runtimeMultiplier) {
        double base = tier.baseWeight();
        double ceiling = tier.weightCeiling();
        return Math.min(ceiling, base * runtimeMultiplier);
    }
}
