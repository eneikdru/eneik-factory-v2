package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class EffectiveWeightCalculatorTest {

    @Test
    void t3WithLargeMultiplierIsCappedAtCeiling() {
        assertEquals(8.0d, EffectiveWeightCalculator.compute(Tier.T3, 10.0d));
    }

    @Test
    void t3BelowCeilingIsNotClamped() {
        assertEquals(5.0d, EffectiveWeightCalculator.compute(Tier.T3, 1.0d));
    }

    @Test
    void t1NeverExceedsHardCeilingEvenWithHugeMultiplier() {
        assertEquals(1.5d, EffectiveWeightCalculator.compute(Tier.T1, 1e9d));
        assertEquals(1.5d, EffectiveWeightCalculator.compute(Tier.T1, Double.MAX_VALUE));
    }

    @Test
    void t2IsCappedAtItsOwnCeiling() {
        assertEquals(4.0d, EffectiveWeightCalculator.compute(Tier.T2, 100.0d));
    }

    @Test
    void negativeMultiplierIsRejected() {
        InvalidWeightInputException ex = assertThrows(InvalidWeightInputException.class,
                () -> EffectiveWeightCalculator.compute(Tier.T3, -1.0d));
        assertEquals(InvalidWeightInputException.Reason.NEGATIVE_MULTIPLIER, ex.reason());
    }

    @Test
    void missingMultiplierIsRejected() {
        InvalidWeightInputException ex = assertThrows(InvalidWeightInputException.class,
                () -> EffectiveWeightCalculator.compute(Tier.T3, null));
        assertEquals(InvalidWeightInputException.Reason.MISSING_MULTIPLIER, ex.reason());
    }

    @Test
    void nonFiniteMultiplierIsRejected() {
        assertEquals(InvalidWeightInputException.Reason.NON_FINITE_MULTIPLIER,
                assertThrows(InvalidWeightInputException.class,
                        () -> EffectiveWeightCalculator.compute(Tier.T3, Double.NaN)).reason());
        assertEquals(InvalidWeightInputException.Reason.NON_FINITE_MULTIPLIER,
                assertThrows(InvalidWeightInputException.class,
                        () -> EffectiveWeightCalculator.compute(Tier.T3, Double.POSITIVE_INFINITY)).reason());
    }

    @Test
    void missingTierIsRejected() {
        InvalidWeightInputException ex = assertThrows(InvalidWeightInputException.class,
                () -> EffectiveWeightCalculator.compute(null, 1.0d));
        assertEquals(InvalidWeightInputException.Reason.MISSING_TIER, ex.reason());
    }

    @Test
    void repeatedComputationIsBitIdentical() {
        double first = EffectiveWeightCalculator.compute(Tier.T2, 1.7d);
        double second = EffectiveWeightCalculator.compute(Tier.T2, 1.7d);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));
    }
}
