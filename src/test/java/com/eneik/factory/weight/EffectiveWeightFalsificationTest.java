package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the effective weight formula.
 *
 * <p>The acceptance criterion is that T1 never exceeds 1.5 under <em>any</em>
 * runtime multiplier. This test sweeps a wide range of multipliers, including
 * adversarial ones, and asserts the ceiling holds for every single value.
 */
class EffectiveWeightFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void t1NeverExceedsOnePointFiveAcrossMultiplierSweep() {
        double[] multipliers = {
            0.0d, 0.1d, 0.5d, 1.0d, 1.4d, 1.5d, 1.6d, 2.0d, 3.0d, 5.0d,
            10.0d, 100.0d, 1_000.0d, 1.0e6d, 1.0e9d, Double.MAX_VALUE,
        };
        for (double multiplier : multipliers) {
            double effective = calculator.compute(Tier.T1, multiplier);
            assertTrue(
                    effective <= 1.5d,
                    "T1 effective weight exceeded 1.5 at multiplier " + multiplier
                            + " (got " + effective + ")");
        }
    }

    @Test
    void t2NeverExceedsFourAcrossMultiplierSweep() {
        double[] multipliers = {0.0d, 1.0d, 1.6d, 2.0d, 10.0d, 1.0e9d, Double.MAX_VALUE};
        for (double multiplier : multipliers) {
            assertTrue(
                    calculator.compute(Tier.T2, multiplier) <= 4.0d,
                    "T2 effective weight exceeded 4.0 at multiplier " + multiplier);
        }
    }

    @Test
    void t3NeverExceedsEightAcrossMultiplierSweep() {
        double[] multipliers = {0.0d, 1.0d, 1.6d, 2.0d, 10.0d, 1.0e9d, Double.MAX_VALUE};
        for (double multiplier : multipliers) {
            assertTrue(
                    calculator.compute(Tier.T3, multiplier) <= 8.0d,
                    "T3 effective weight exceeded 8.0 at multiplier " + multiplier);
        }
    }

    @Test
    void effectiveWeightIsMonotonicNonDecreasingInMultiplier() {
        double previous = -1.0d;
        for (double multiplier = 0.0d; multiplier <= 10.0d; multiplier += 0.25d) {
            double current = calculator.compute(Tier.T2, multiplier);
            assertTrue(
                    current >= previous,
                    "effective weight must not decrease as multiplier grows");
            previous = current;
        }
    }

    @Test
    void effectiveWeightIsNeverNegativeForValidInput() {
        for (double multiplier = 0.0d; multiplier <= 5.0d; multiplier += 0.5d) {
            for (Tier tier : Tier.values()) {
                assertTrue(
                        calculator.compute(tier, multiplier) >= 0.0d,
                        "effective weight must be non-negative for " + tier);
            }
        }
    }

    @Test
    void negativeAndNonFiniteMultipliersAreRejected() {
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, -0.0001d));
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, Double.NaN));
        assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(Tier.T1, Double.NEGATIVE_INFINITY));
    }

    @Test
    void t1CeilingIsExactAtSaturation() {
        assertEquals(1.5d, calculator.compute(Tier.T1, 1.5d), 0.0d);
        assertEquals(1.5d, calculator.compute(Tier.T1, 2.0d), 0.0d);
    }
}
