package com.eneik.factory.weights;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EffectiveWeightCalculatorTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void t3WithLargeMultiplierIsCappedAtCeiling() {
        assertEquals(8.0d, calculator.compute(Tier.T3, 10.0d), 0.0d);
    }

    @Test
    void t1NeverExceedsCeilingEvenWithHugeMultiplier() {
        double result = calculator.compute(Tier.T1, 1e9d);
        assertTrue(result <= 1.5d, "T1 must never exceed 1.5, got " + result);
        assertEquals(1.5d, result, 0.0d);
    }

    @Test
    void t2IsCappedAtItsCeiling() {
        assertEquals(4.0d, calculator.compute(Tier.T2, 100.0d), 0.0d);
    }

    @Test
    void belowCeilingReturnsRawProduct() {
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
                assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T3, (Double) null));
        assertEquals("multiplier", ex.field());
    }

    @Test
    void missingTierIsRejected() {
        WeightValidationException ex =
                assertThrows(WeightValidationException.class, () -> calculator.compute(null, 1.0d));
        assertEquals("tier", ex.field());
    }

    @Test
    void nanAndInfiniteMultipliersAreRejected() {
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T2, Double.NaN));
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T2, Double.POSITIVE_INFINITY));
    }

    @Test
    void repeatedComputationIsBitIdentical() {
        long first = Double.doubleToRawLongBits(calculator.compute(Tier.T3, 1.7d));
        long second = Double.doubleToRawLongBits(calculator.compute(Tier.T3, 1.7d));
        assertEquals(first, second);
    }
}
