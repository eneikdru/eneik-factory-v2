package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EffectiveWeightCalculatorTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void t3WithLargeMultiplierIsClampedToCeiling() {
        double result = calculator.compute(Tier.T3, 5.0d, 10.0d);
        assertEquals(8.0d, result, 0.0d);
    }

    @Test
    void t1NeverExceedsHardCeilingEvenWithHugeMultiplier() {
        double result = calculator.compute(Tier.T1, 1.0d, 1.0e9d);
        assertEquals(1.5d, result, 0.0d);
        assertTrue(result <= Tier.T1.ceiling());
    }

    @Test
    void t2IsClampedToItsOwnCeiling() {
        double result = calculator.compute(Tier.T2, 2.5d, 100.0d);
        assertEquals(4.0d, result, 0.0d);
    }

    @Test
    void belowCeilingReturnsRawProduct() {
        double result = calculator.compute(Tier.T3, 5.0d, 1.2d);
        assertEquals(6.0d, result, 0.0d);
    }

    @Test
    void negativeMultiplierIsRejected() {
        assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T3, 5.0d, -1.0d));
    }

    @Test
    void zeroMultiplierIsRejected() {
        assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T3, 5.0d, 0.0d));
    }

    @Test
    void nonFiniteMultiplierIsRejected() {
        assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T3, 5.0d, Double.NaN));
        assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T3, 5.0d, Double.POSITIVE_INFINITY));
    }

    @Test
    void nonPositiveBaseWeightIsRejected() {
        assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T3, 0.0d, 1.0d));
        assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T3, -5.0d, 1.0d));
    }

    @Test
    void nullTierIsRejected() {
        assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 5.0d, 1.0d));
    }

    @Test
    void repeatedComputationIsBitIdentical() {
        double first = calculator.compute(Tier.T3, 5.0d, 1.37d);
        double second = calculator.compute(Tier.T3, 5.0d, 1.37d);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));
    }
}
