package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EffectiveWeightCalculatorTest {

    private static final double EPSILON = 1e-9d;

    @Test
    void t3CapWinsOverProduct() {
        EffectiveWeight result = EffectiveWeightCalculator.resolve(5.0d, 8.0d, 2.0d);
        assertEquals(8.0d, result.getValue(), EPSILON);
        assertEquals(EffectiveWeight.DecidedBy.CAP, result.getDecidedBy());
    }

    @Test
    void t1NeverExceedsHardCeiling() {
        double[] multipliers = {0.0d, 0.5d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d};
        for (double multiplier : multipliers) {
            EffectiveWeight result = EffectiveWeightCalculator.resolve(1.0d, 1.5d, multiplier);
            assertTrue(result.getValue() <= 1.5d + EPSILON,
                    "T1 exceeded 1.5 for multiplier " + multiplier + ": " + result.getValue());
        }
    }

    @Test
    void productDecidesWhenBelowCap() {
        EffectiveWeight result = EffectiveWeightCalculator.resolve(1.0d, 1.5d, 1.2d);
        assertEquals(1.2d, result.getValue(), EPSILON);
        assertEquals(EffectiveWeight.DecidedBy.PRODUCT, result.getDecidedBy());
    }

    @Test
    void tiersAreStrictlyOrderedAtEqualMultiplier() {
        double multiplier = 1.0d;
        double t3 = EffectiveWeightCalculator.resolve(5.0d, 8.0d, multiplier).getValue();
        double t2 = EffectiveWeightCalculator.resolve(2.5d, 4.0d, multiplier).getValue();
        double t1 = EffectiveWeightCalculator.resolve(1.0d, 1.5d, multiplier).getValue();
        assertTrue(t3 > t2, "T3 must exceed T2");
        assertTrue(t2 > t1, "T2 must exceed T1");
    }

    @Test
    void rejectsNegativeMultiplier() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> EffectiveWeightCalculator.resolve(5.0d, 8.0d, -1.0d));
        assertEquals(WeightValidationException.CODE_MULTIPLIER_NEGATIVE, ex.getCode());
        assertEquals("runtime_multiplier", ex.getField());
    }

    @Test
    void rejectsNaNMultiplier() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> EffectiveWeightCalculator.resolve(5.0d, 8.0d, Double.NaN));
        assertEquals(WeightValidationException.CODE_MULTIPLIER_NOT_FINITE, ex.getCode());
    }

    @Test
    void rejectsInfiniteMultiplier() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> EffectiveWeightCalculator.resolve(5.0d, 8.0d, Double.POSITIVE_INFINITY));
        assertEquals(WeightValidationException.CODE_MULTIPLIER_NOT_FINITE, ex.getCode());
    }

    @Test
    void rejectsNegativeBase() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> EffectiveWeightCalculator.resolve(-1.0d, 8.0d, 1.0d));
        assertEquals(WeightValidationException.CODE_BASE_NEGATIVE, ex.getCode());
    }
}
