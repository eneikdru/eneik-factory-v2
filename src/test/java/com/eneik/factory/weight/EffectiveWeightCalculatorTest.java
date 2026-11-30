package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class EffectiveWeightCalculatorTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void t3WithMultiplierTenIsClampedToCeiling() throws Exception {
        assertEquals(8.0d, calculator.compute(Tier.T3, 10.0d), 0.0d);
    }

    @Test
    void t1NeverExceedsHardCeilingEvenWithHugeMultiplier() throws Exception {
        assertEquals(1.5d, calculator.compute(Tier.T1, 1e9d), 0.0d);
    }

    @Test
    void t2IsClampedToItsCeiling() throws Exception {
        assertEquals(4.0d, calculator.compute(Tier.T2, 100.0d), 0.0d);
    }

    @Test
    void belowCeilingReturnsRawProduct() throws Exception {
        assertEquals(2.5d, calculator.compute(Tier.T3, 0.5d), 0.0d);
    }

    @Test
    void negativeMultiplierIsRejected() {
        WeightValidationException ex =
                assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T3, -1.0d));
        assertEquals("multiplier", ex.field());
    }

    @Test
    void missingMultiplierIsRejected() {
        WeightValidationException ex =
                assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T3, null));
        assertEquals("multiplier", ex.field());
    }

    @Test
    void missingTierIsRejected() {
        WeightValidationException ex =
                assertThrows(WeightValidationException.class, () -> calculator.compute(null, 1.0d));
        assertEquals("tier", ex.field());
    }

    @Test
    void nonFiniteMultiplierIsRejected() {
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T3, Double.NaN));
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T3, Double.POSITIVE_INFINITY));
    }

    @Test
    void repeatedComputationIsBitIdentical() throws Exception {
        double first = calculator.compute(Tier.T2, 1.3d);
        double second = calculator.compute(Tier.T2, 1.3d);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));
    }
}
