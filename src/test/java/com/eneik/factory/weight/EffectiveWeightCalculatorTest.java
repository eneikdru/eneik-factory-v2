package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class EffectiveWeightCalculatorTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void t3WithLargeMultiplierIsClampedToCeiling() {
        assertEquals(8.0d, calculator.compute(Tier.T3, 5.0d, 10.0d), 0.0d);
    }

    @Test
    void t1NeverExceedsCeilingEvenWithHugeMultiplier() {
        assertEquals(1.5d, calculator.compute(Tier.T1, 1.0d, 1e9d), 0.0d);
        assertEquals(1.5d, calculator.compute(Tier.T1, 1.0d, Double.MAX_VALUE), 0.0d);
    }

    @Test
    void t2IsClampedToItsCeiling() {
        assertEquals(4.0d, calculator.compute(Tier.T2, 2.5d, 100.0d), 0.0d);
    }

    @Test
    void belowCeilingIsReturnedUnchanged() {
        assertEquals(2.0d, calculator.compute(Tier.T3, 5.0d, 0.4d), 0.0d);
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
    void missingTierIsRejected() {
        assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 5.0d, 1.0d));
    }

    @Test
    void invalidBaseWeightIsRejected() {
        assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T3, -5.0d, 1.0d));
        assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T3, 0.0d, 1.0d));
    }

    @Test
    void repeatedComputationIsBitIdentical() {
        double first = calculator.compute(Tier.T3, 5.0d, 1.37d);
        double second = calculator.compute(Tier.T3, 5.0d, 1.37d);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));
    }
}
