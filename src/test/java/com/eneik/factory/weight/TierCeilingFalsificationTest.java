package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * Falsification suite for the weighted entity registry tier ceilings.
 *
 * <p>The claim under test is: T1 (base 1.0) can never exceed its hard ceiling of 1.5 under any
 * runtime multiplier, and the ordering T3 &gt;&gt; T2 &gt;&gt; T1 holds at the ceilings. These tests
 * actively try to break that claim with adversarial multipliers rather than merely observing a
 * green run on benign input.
 */
class TierCeilingFalsificationTest {

    private static final double T1_HARD_CEILING = 1.5d;
    private static final double T2_CEILING = 4.0d;
    private static final double T3_CEILING = 8.0d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void t1NeverExceedsHardCeilingAcrossAdversarialMultipliers() {
        double[] multipliers = {
            0.0d, 1.0d, 1.4d, 1.5d, 1.5000001d, 2.0d, 3.0d, 10.0d, 1.0e6d, 1.0e12d, Double.MAX_VALUE
        };
        for (double multiplier : multipliers) {
            double weight = calculator.compute(Tier.T1, multiplier);
            assertTrue(
                    weight <= T1_HARD_CEILING,
                    "T1 weight " + weight + " exceeded hard ceiling 1.5 at multiplier " + multiplier);
        }
    }

    @Test
    void t1NeverExceedsHardCeilingAcrossSeededRandomMultipliers() {
        Random random = new Random(20261129L);
        for (int i = 0; i < 5000; i++) {
            double multiplier = random.nextDouble() * 1.0e9d;
            double weight = calculator.compute(Tier.T1, multiplier);
            assertTrue(
                    weight <= T1_HARD_CEILING,
                    "T1 weight " + weight + " exceeded hard ceiling 1.5 at multiplier " + multiplier);
        }
    }

    @Test
    void tierOrderingHoldsAtCeilings() {
        double t1 = calculator.compute(Tier.T1, 1.0e9d);
        double t2 = calculator.compute(Tier.T2, 1.0e9d);
        double t3 = calculator.compute(Tier.T3, 1.0e9d);

        assertEquals(T1_HARD_CEILING, t1, 0.0d);
        assertEquals(T2_CEILING, t2, 0.0d);
        assertEquals(T3_CEILING, t3, 0.0d);
        assertTrue(t3 > t2, "T3 ceiling must exceed T2 ceiling");
        assertTrue(t2 > t1, "T2 ceiling must exceed T1 ceiling");
    }

    @Test
    void t1CeilingIsReachedButNeverOvershot() {
        // 1.0 base * 1.5 multiplier == exactly the ceiling; 1.6 must clamp back to 1.5.
        assertEquals(T1_HARD_CEILING, calculator.compute(Tier.T1, 1.5d), 0.0d);
        assertEquals(T1_HARD_CEILING, calculator.compute(Tier.T1, 1.6d), 0.0d);
    }
}
