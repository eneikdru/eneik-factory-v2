package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Acceptance tests for {@link EffectiveWeightCalculator}.
 */
class EffectiveWeightCalculatorAcceptanceTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void t3WithMultiplierTenIsClampedToCeilingEight() {
        double result = calculator.compute(Tier.T3, 10.0d);
        assertEquals(8.0d, result);
    }

    @Test
    void t1NeverExceedsHardCeilingUnderExtremeMultipliers() {
        double[] multipliers = {1.5d, 2.0d, 1e9d, 1e18d, Double.MAX_VALUE};
        for (double multiplier : multipliers) {
            double result = calculator.compute(Tier.T1, multiplier);
            assertTrue(result <= 1.5d, "T1 effective weight exceeded 1.5 for multiplier " + multiplier);
            assertEquals(1.5d, result);
        }
    }

    @Test
    void t2RespectsBaseAndCeiling() {
        assertEquals(2.5d, calculator.compute(Tier.T2, 1.0d));
        assertEquals(4.0d, calculator.compute(Tier.T2, 1.6d));
        assertEquals(4.0d, calculator.compute(Tier.T2, 100.0d));
    }

    @Test
    void negativeOrMissingOrNonFiniteMultiplierThrowsValidationException() {
        WeightValidationException nullMultiplier = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(Tier.T1, null));
        assertEquals("multiplier", nullMultiplier.field());

        WeightValidationException negativeMultiplier = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(Tier.T2, -0.0001d));
        assertEquals("multiplier", negativeMultiplier.field());

        WeightValidationException nanMultiplier = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(Tier.T3, Double.NaN));
        assertEquals("multiplier", nanMultiplier.field());

        WeightValidationException infMultiplier = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(Tier.T3, Double.POSITIVE_INFINITY));
        assertEquals("multiplier", infMultiplier.field());

        WeightValidationException nullTier = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", nullTier.field());
    }

    @Test
    void repeatedComputationsAreBitIdentical() {
        double[] multipliers = {0.0d, -0.0d, 0.3333333333333333d, 1.25d, 10.0d, 1e9d};
        for (Tier tier : Tier.values()) {
            for (double multiplier : multipliers) {
                double first = calculator.compute(tier, multiplier);
                double second = calculator.compute(tier, multiplier);
                assertEquals(
                        Double.doubleToRawLongBits(first),
                        Double.doubleToRawLongBits(second),
                        "Expected bit-identical result for tier " + tier + " and multiplier " + multiplier);
            }
        }
    }
}
