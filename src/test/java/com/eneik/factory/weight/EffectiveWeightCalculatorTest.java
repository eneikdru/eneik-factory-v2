package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EffectiveWeightCalculatorTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void t3WithBase5AndMultiplier10ClampsToCeiling8() {
        double result = calculator.compute(Tier.T3, 10.0d);
        assertEquals(8.0d, result);
    }

    @Test
    void t1NeverExceedsHardCeilingUnderExtremeMultiplier() {
        double result = calculator.compute(Tier.T1, 1e9d);
        assertEquals(1.5d, result);
        assertTrue(result <= 1.5d);
    }

    @Test
    void t2ComputesAndClampsToCeiling4() {
        assertEquals(2.5d, calculator.compute(Tier.T2, 1.0d));
        assertEquals(4.0d, calculator.compute(Tier.T2, 2.0d));
    }

    @Test
    void negativeOrMissingMultiplierThrowsTypedValidationError() {
        WeightValidationException negativeError = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(Tier.T1, -0.1d));
        assertEquals("multiplier", negativeError.field());

        WeightValidationException nullError = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(Tier.T3, null));
        assertEquals("multiplier", nullError.field());
    }

    @Test
    void nonFiniteMultiplierThrowsTypedValidationError() {
        WeightValidationException nanError = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(Tier.T2, Double.NaN));
        assertEquals("multiplier", nanError.field());

        WeightValidationException infError = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(Tier.T2, Double.POSITIVE_INFINITY));
        assertEquals("multiplier", infError.field());
    }

    @Test
    void nullOrUnknownTierThrowsTypedValidationError() {
        WeightValidationException nullTier = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute((Tier) null, 1.0d));
        assertEquals("tier", nullTier.field());

        WeightValidationException unknownTier = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute("T4", 1.0d));
        assertEquals("tier", unknownTier.field());
    }

    @Test
    void repeatedComputationProducesBitIdenticalResults() {
        double[] multipliers = {0.0d, -0.0d, 0.3333333333333333d, 1.0d, 10.0d, 1e9d};
        for (Tier tier : Tier.values()) {
            for (double multiplier : multipliers) {
                double first = calculator.compute(tier, multiplier);
                double second = calculator.compute(tier, multiplier);
                assertEquals(
                        Double.doubleToRawLongBits(first),
                        Double.doubleToRawLongBits(second),
                        "Expected bit-identical result for tier=" + tier + ", multiplier=" + multiplier);
            }
        }
    }
}
