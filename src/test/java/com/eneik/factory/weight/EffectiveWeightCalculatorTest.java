package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class EffectiveWeightCalculatorTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void t3WithMultiplierTenIsClampedToCeiling() {
        assertEquals(8.0d, calculator.compute(Tier.T3, 10.0d));
    }

    @Test
    void t1NeverExceedsHardCeilingEvenWithHugeMultiplier() {
        assertEquals(1.5d, calculator.compute(Tier.T1, 1.0e9d));
        assertEquals(1.5d, calculator.compute(Tier.T1, Double.MAX_VALUE));
    }

    @Test
    void t2IsClampedToItsCeiling() {
        assertEquals(4.0d, calculator.compute(Tier.T2, 100.0d));
    }

    @Test
    void belowCeilingReturnsRawProduct() {
        assertEquals(5.0d, calculator.compute(Tier.T3, 1.0d));
        assertEquals(2.5d, calculator.compute(Tier.T2, 1.0d));
        assertEquals(1.0d, calculator.compute(Tier.T1, 1.0d));
    }

    @Test
    void negativeMultiplierIsRejected() {
        InvalidMultiplierException ex = assertThrows(InvalidMultiplierException.class,
                () -> calculator.compute(Tier.T3, -1.0d));
        assertEquals(-1.0d, ex.rejectedMultiplier());
    }

    @Test
    void missingMultiplierIsRejected() {
        InvalidMultiplierException ex = assertThrows(InvalidMultiplierException.class,
                () -> calculator.compute(Tier.T3, null));
        assertEquals(null, ex.rejectedMultiplier());
    }

    @Test
    void nonFiniteMultiplierIsRejected() {
        assertThrows(InvalidMultiplierException.class,
                () -> calculator.compute(Tier.T3, Double.NaN));
        assertThrows(InvalidMultiplierException.class,
                () -> calculator.compute(Tier.T3, Double.POSITIVE_INFINITY));
    }

    @Test
    void nullTierIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> calculator.compute(null, 1.0d));
    }

    @Test
    void repeatedComputationIsBitIdentical() {
        double first = calculator.compute(Tier.T3, 1.37d);
        double second = calculator.compute(Tier.T3, 1.37d);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));
    }
}
