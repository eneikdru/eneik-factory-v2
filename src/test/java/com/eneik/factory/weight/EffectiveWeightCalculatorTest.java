package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class EffectiveWeightCalculatorTest {

    @Test
    void t3WithLargeMultiplierIsClampedToCeiling() {
        // Given T3 base 5.0 and multiplier 10 -> raw 50.0, clamped to 8.0
        assertEquals(8.0, EffectiveWeightCalculator.compute(Tier.T3, 10.0), 0.0);
    }

    @Test
    void t1NeverExceedsCeilingEvenWithHugeMultiplier() {
        assertEquals(1.5, EffectiveWeightCalculator.compute(Tier.T1, 1e9), 0.0);
        assertEquals(1.5, EffectiveWeightCalculator.compute(Tier.T1, Double.MAX_VALUE), 0.0);
    }

    @Test
    void t2IsClampedToItsCeiling() {
        assertEquals(4.0, EffectiveWeightCalculator.compute(Tier.T2, 100.0), 0.0);
    }

    @Test
    void belowCeilingReturnsRawProduct() {
        assertEquals(2.5, EffectiveWeightCalculator.compute(Tier.T3, 0.5), 0.0);
        assertEquals(1.0, EffectiveWeightCalculator.compute(Tier.T1, 1.0), 0.0);
    }

    @Test
    void negativeMultiplierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> EffectiveWeightCalculator.compute(Tier.T3, -1.0));
        assertEquals(WeightValidationException.Reason.NEGATIVE_MULTIPLIER, ex.reason());
    }

    @Test
    void missingMultiplierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> EffectiveWeightCalculator.compute(Tier.T3, null));
        assertEquals(WeightValidationException.Reason.MISSING_MULTIPLIER, ex.reason());
    }

    @Test
    void nonFiniteMultiplierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> EffectiveWeightCalculator.compute(Tier.T3, Double.NaN));
        assertEquals(WeightValidationException.Reason.NON_FINITE_MULTIPLIER, ex.reason());
    }

    @Test
    void missingTierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> EffectiveWeightCalculator.compute(null, 1.0));
        assertEquals(WeightValidationException.Reason.MISSING_TIER, ex.reason());
    }

    @Test
    void repeatedComputationIsBitIdentical() {
        double first = EffectiveWeightCalculator.compute(Tier.T3, 1.7);
        double second = EffectiveWeightCalculator.compute(Tier.T3, 1.7);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));
    }
}
