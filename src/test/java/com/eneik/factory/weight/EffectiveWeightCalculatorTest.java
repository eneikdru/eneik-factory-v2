package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class EffectiveWeightCalculatorTest {

    @Test
    void t3WithLargeMultiplierIsCappedAtEight() {
        assertEquals(8.0d, EffectiveWeightCalculator.compute(Tier.T3, 10.0d), 0.0d);
    }

    @Test
    void t3BelowCeilingIsNotClamped() {
        assertEquals(5.0d, EffectiveWeightCalculator.compute(Tier.T3, 1.0d), 0.0d);
    }

    @Test
    void t2IsCappedAtFour() {
        assertEquals(4.0d, EffectiveWeightCalculator.compute(Tier.T2, 100.0d), 0.0d);
    }

    @Test
    void t1NeverExceedsHardCeilingEvenWithHugeMultiplier() {
        assertEquals(1.5d, EffectiveWeightCalculator.compute(Tier.T1, 1.0e9d), 0.0d);
    }

    @Test
    void t1WithOverflowingMultiplierStillCapped() {
        assertEquals(1.5d, EffectiveWeightCalculator.compute(Tier.T1, Double.MAX_VALUE), 0.0d);
    }

    @Test
    void negativeMultiplierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> EffectiveWeightCalculator.compute(Tier.T3, -1.0d));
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
                () -> EffectiveWeightCalculator.compute(null, 1.0d));
        assertEquals(WeightValidationException.Reason.MISSING_TIER, ex.reason());
    }

    @Test
    void repeatedComputationIsBitIdentical() {
        double first = EffectiveWeightCalculator.compute(Tier.T3, 1.37d);
        double second = EffectiveWeightCalculator.compute(Tier.T3, 1.37d);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));
    }
}
