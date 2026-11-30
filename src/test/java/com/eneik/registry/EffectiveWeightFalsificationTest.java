package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the weighted entity registry.
 *
 * <p>The invariant under attack: T1 must never exceed its hard ceiling of 1.5 under any runtime
 * multiplier, and the tier ordering T3 &gt; T2 &gt; T1 must hold. These tests try to break that
 * invariant rather than merely confirm it on a benign input.
 */
class EffectiveWeightFalsificationTest {

    private static final double EPSILON = 1e-9;

    @Test
    void t1NeverExceedsHardCeilingUnderAnyMultiplier() {
        double[] multipliers = {0.0, 0.5, 1.0, 1.5, 2.0, 10.0, 1000.0, Double.MAX_VALUE};
        for (double multiplier : multipliers) {
            double effective = EffectiveWeightCalculator.effectiveWeight(Tier.T1, multiplier);
            assertTrue(effective <= 1.5 + EPSILON,
                    "T1 effective weight must never exceed 1.5, got " + effective + " at multiplier " + multiplier);
        }
    }

    @Test
    void t3OutranksT2OutranksT1AtNominalMultiplier() {
        double t3 = EffectiveWeightCalculator.effectiveWeight(Tier.T3, 1.0);
        double t2 = EffectiveWeightCalculator.effectiveWeight(Tier.T2, 1.0);
        double t1 = EffectiveWeightCalculator.effectiveWeight(Tier.T1, 1.0);
        assertTrue(t3 > t2, "T3 must outrank T2");
        assertTrue(t2 > t1, "T2 must outrank T1");
    }

    @Test
    void t3AndT2RespectTheirMaxima() {
        double t3 = EffectiveWeightCalculator.effectiveWeight(Tier.T3, 1000.0);
        double t2 = EffectiveWeightCalculator.effectiveWeight(Tier.T2, 1000.0);
        assertTrue(t3 <= 8.0 + EPSILON, "T3 must be capped at 8.0, got " + t3);
        assertTrue(t2 <= 4.0 + EPSILON, "T2 must be capped at 4.0, got " + t2);
    }

    @Test
    void negativeMultiplierIsRejectedNotSilentlyClamped() {
        assertThrows(IllegalArgumentException.class,
                () -> EffectiveWeightCalculator.effectiveWeight(Tier.T1, -1.0),
                "a negative runtime multiplier is a malformed input and must be rejected");
    }

    @Test
    void effectiveWeightIsDeterministic() {
        double first = EffectiveWeightCalculator.effectiveWeight(Tier.T2, 1.7);
        double second = EffectiveWeightCalculator.effectiveWeight(Tier.T2, 1.7);
        assertEquals(first, second, EPSILON, "effective weight must be deterministic for a fixed input");
    }
}
