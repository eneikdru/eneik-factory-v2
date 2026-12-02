package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EffectiveWeightCalculatorTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void t3ClampsToCeilingWhenMultiplierExceedsCap() {
        double result = calculator.compute(Tier.T3, 10.0d);
        assertEquals(8.0d, result);
    }

    @Test
    void t1NeverExceedsHardCeilingForLargeMultipliers() {
        assertEquals(1.5d, calculator.compute(Tier.T1, 1e9d));
        assertEquals(1.5d, calculator.compute(Tier.T1, Double.MAX_VALUE));
        assertTrue(calculator.compute(Tier.T1, 1.5d) <= 1.5d);
    }

    @Test
    void unclampedMultiplierScalesBaseWeight() {
        assertEquals(5.0d, calculator.compute(Tier.T3, 1.0d));
        assertEquals(2.5d, calculator.compute(Tier.T2, 1.0d));
        assertEquals(4.0d, calculator.compute(Tier.T2, 10.0d));
        assertEquals(1.0d, calculator.compute(Tier.T1, 1.0d));
    }

    @Test
    void negativeNullOrNonFiniteMultiplierThrowsValidationError() {
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, null));
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, -0.01d));
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T2, -1.0d));
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T3, Double.NaN));
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T3, Double.POSITIVE_INFINITY));
        assertThrows(WeightValidationException.class, () -> calculator.compute(null, 1.0d));
    }

    @Test
    void repeatedComputationIsBitIdentical() {
        double first = calculator.compute(Tier.T2, 1.375d);
        double second = calculator.compute(Tier.T2, 1.375d);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));

        double zero = calculator.compute(Tier.T3, 0.0d);
        double negZero = calculator.compute(Tier.T3, -0.0d);
        assertEquals(Double.doubleToLongBits(0.0d), Double.doubleToLongBits(zero));
        assertEquals(Double.doubleToLongBits(0.0d), Double.doubleToLongBits(negZero));
    }
}
