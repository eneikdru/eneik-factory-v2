package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class EffectiveWeightCalculatorTest {

    @Test
    void t3WithMultiplierTenIsClampedToCeiling() {
        double result = EffectiveWeightCalculator.compute(Tier.T3, 5.0d, 10.0d);
        assertEquals(8.0d, result, 0.0d);
    }

    @Test
    void t1NeverExceedsHardCeilingEvenWithHugeMultiplier() {
        double result = EffectiveWeightCalculator.compute(Tier.T1, 1.0d, 1.0e9d);
        assertEquals(1.5d, result, 0.0d);
    }

    @Test
    void t2IsClampedToItsCeiling() {
        double result = EffectiveWeightCalculator.compute(Tier.T2, 2.5d, 100.0d);
        assertEquals(4.0d, result, 0.0d);
    }

    @Test
    void belowCeilingReturnsRawProduct() {
        double result = EffectiveWeightCalculator.compute(Tier.T3, 5.0d, 1.0d);
        assertEquals(5.0d, result, 0.0d);
    }

    @Test
    void negativeMultiplierIsRejected() {
        assertThrows(WeightValidationException.class,
                () -> EffectiveWeightCalculator.compute(Tier.T3, 5.0d, -1.0d));
    }

    @Test
    void missingMultiplierIsRejected() {
        assertThrows(WeightValidationException.class,
                () -> EffectiveWeightCalculator.compute(Tier.T3, 5.0d, null));
    }

    @Test
    void nonFiniteMultiplierIsRejected() {
        assertThrows(WeightValidationException.class,
                () -> EffectiveWeightCalculator.compute(Tier.T3, 5.0d, Double.NaN));
    }

    @Test
    void nullTierIsRejected() {
        assertThrows(WeightValidationException.class,
                () -> EffectiveWeightCalculator.compute(null, 5.0d, 1.0d));
    }

    @Test
    void repeatedComputationIsBitIdentical() {
        double first = EffectiveWeightCalculator.compute(Tier.T2, 2.5d, 1.3d);
        double second = EffectiveWeightCalculator.compute(Tier.T2, 2.5d, 1.3d);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));
    }
}
