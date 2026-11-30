package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class EffectiveWeightCalculatorTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void t3WithLargeMultiplierIsClampedToCeiling() {
        assertEquals(8.0d, calculator.compute(Tier.T3, 10.0d), 0.0d);
    }

    @Test
    void t3BelowCeilingIsNotClamped() {
        assertEquals(5.0d, calculator.compute(Tier.T3, 1.0d), 0.0d);
    }

    @Test
    void t2IsClampedToItsCeiling() {
        assertEquals(4.0d, calculator.compute(Tier.T2, 10.0d), 0.0d);
    }

    @Test
    void t1NeverExceedsHardCeilingEvenWithExtremeMultiplier() {
        assertEquals(1.5d, calculator.compute(Tier.T1, 1.0e9d), 0.0d);
    }

    @Test
    void t1BelowCeilingIsNotClamped() {
        assertEquals(1.0d, calculator.compute(Tier.T1, 1.0d), 0.0d);
    }

    @Test
    void negativeMultiplierIsRejected() {
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T3, -1.0d));
    }

    @Test
    void nullMultiplierIsRejected() {
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T3, null));
    }

    @Test
    void nullTierIsRejected() {
        assertThrows(WeightValidationException.class, () -> calculator.compute(null, 1.0d));
    }

    @Test
    void nonFiniteMultiplierIsRejected() {
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T3, Double.NaN));
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T3, Double.POSITIVE_INFINITY));
    }

    @Test
    void sameInputsProduceBitIdenticalResults() {
        double first = calculator.compute(Tier.T3, 1.3d);
        double second = calculator.compute(Tier.T3, 1.3d);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));
    }
}
