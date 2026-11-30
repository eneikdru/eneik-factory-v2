package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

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
    }

    @Test
    void t2IsClampedToItsCeiling() {
        double result = calculator.compute(Tier.T2, 2.5d, 100.0d);
        assertEquals(4.0d, result, 0.0d);
    }

    @Test
    void belowCeilingIsReturnedUnchanged() {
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
    void identicalInputsProduceBitIdenticalResults() {
        double first = calculator.compute(Tier.T2, 2.5d, 1.3d);
        double second = calculator.compute(Tier.T2, 2.5d, 1.3d);
        assertEquals(Double.doubleToRawLongBits(first), Double.doubleToRawLongBits(second));
    }

    @Test
    void tierDefaultsMatchCharter() {
        assertEquals(5.0d, Tier.T3.baseWeight(), 0.0d);
        assertEquals(8.0d, Tier.T3.ceiling(), 0.0d);
        assertEquals(2.5d, Tier.T2.baseWeight(), 0.0d);
        assertEquals(4.0d, Tier.T2.ceiling(), 0.0d);
        assertEquals(1.0d, Tier.T1.baseWeight(), 0.0d);
        assertEquals(1.5d, Tier.T1.ceiling(), 0.0d);
    }
}
