package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * Falsification sweep for the effective-weight formula
 * {@code min(max_weight, base_weight * runtime_multiplier)}.
 *
 * <p>The sweep uses a fixed seed so every run exercises exactly the same
 * multiplier sequence; a failure is reproducible from the seed alone.
 */
class EffectiveWeightFalsificationTest {

    private static final long SEED = 20261129231508741L;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void t1NeverExceedsHardCeilingAcrossSeededSweep() {
        Random random = new Random(SEED);
        for (int i = 0; i < 10_000; i++) {
            double multiplier = random.nextDouble() * 1.0e6d;
            double effective = calculator.compute(Tier.T1, multiplier);
            assertTrue(
                    effective <= 1.5d,
                    "T1 exceeded hard ceiling 1.5 at multiplier " + multiplier
                            + " -> " + effective);
            assertTrue(effective >= 0.0d, "T1 effective weight must be non-negative");
        }
    }

    @Test
    void t2NeverExceedsItsCeilingAcrossSeededSweep() {
        Random random = new Random(SEED + 1);
        for (int i = 0; i < 10_000; i++) {
            double multiplier = random.nextDouble() * 1.0e6d;
            double effective = calculator.compute(Tier.T2, multiplier);
            assertTrue(effective <= 4.0d, "T2 exceeded ceiling 4.0 at multiplier " + multiplier);
        }
    }

    @Test
    void t3NeverExceedsItsCeilingAcrossSeededSweep() {
        Random random = new Random(SEED + 2);
        for (int i = 0; i < 10_000; i++) {
            double multiplier = random.nextDouble() * 1.0e6d;
            double effective = calculator.compute(Tier.T3, multiplier);
            assertTrue(effective <= 8.0d, "T3 exceeded ceiling 8.0 at multiplier " + multiplier);
        }
    }

    @Test
    void tierDominanceHoldsForEveryMultiplierInSweep() {
        Random random = new Random(SEED + 3);
        for (int i = 0; i < 5_000; i++) {
            double multiplier = random.nextDouble() * 100.0d;
            double t3 = calculator.compute(Tier.T3, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t1 = calculator.compute(Tier.T1, multiplier);
            assertTrue(t3 >= t2, "T3 must dominate T2 at multiplier " + multiplier);
            assertTrue(t2 >= t1, "T2 must dominate T1 at multiplier " + multiplier);
        }
    }

    @Test
    void ceilingIsIdempotentUnderRepeatedClamping() {
        double once = calculator.compute(Tier.T1, 1.0e9d);
        double twice = calculator.compute(Tier.T1, once);
        assertEquals(1.5d, once, 0.0d);
        assertEquals(1.5d, twice, 0.0d);
    }
}
