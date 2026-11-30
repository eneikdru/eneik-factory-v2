package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EffectiveWeightCalculatorTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void t3WithMultiplierTenIsClampedToCeiling() {
        assertEquals(8.0d, calculator.compute(Tier.T3, 10.0d), 0.0d);
    }

    @Test
    void t1NeverExceedsCeilingEvenWithHugeMultiplier() {
        double result = calculator.compute(Tier.T1, 1e9d);
        assertTrue(result <= 1.5d, "T1 must never exceed 1.5, got " + result);
        assertEquals(1.5d, result, 0.0d);
    }

    @Test
    void t2IsClampedToItsOwnCeiling() {
        assertEquals(4.0d, calculator.compute(Tier.T2, 100.0d), 0.0d);
    }

    @Test
    void belowCeilingReturnsRawProduct() {
        assertEquals(5.0d, calculator.compute(Tier.T3, 1.0d), 0.0d);
        assertEquals(2.5d, calculator.compute(Tier.T2, 1.0d), 0.0d);
        assertEquals(1.0d, calculator.compute(Tier.T1, 1.0d), 0.0d);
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
    void sameInputsProduceBitIdenticalResults() {
        double first = calculator.compute(Tier.T3, 1.37d);
        double second = calculator.compute(Tier.T3, 1.37d);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));
    }
}
