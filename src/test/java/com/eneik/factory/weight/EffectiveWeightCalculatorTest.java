package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EffectiveWeightCalculatorTest {

    private static final double T3_BASE = 5.0d;
    private static final double T3_MAX = 8.0d;
    private static final double T2_BASE = 2.5d;
    private static final double T2_MAX = 4.0d;
    private static final double T1_BASE = 1.0d;
    private static final double T1_MAX = 1.5d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void t3CapWinsOverProduct() {
        EffectiveWeightCalculator.EffectiveWeight result =
                calculator.resolve(T3_BASE, 2.0d, T3_MAX);
        assertEquals(8.0d, result.getValue(), 1e-9);
        assertEquals(EffectiveWeightCalculator.DecisionTerm.CAP, result.getDecidedBy());
    }

    @Test
    void t1NeverExceedsHardCeiling() {
        double[] multipliers = {0.0d, 0.5d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d};
        for (double multiplier : multipliers) {
            EffectiveWeightCalculator.EffectiveWeight result =
                    calculator.resolve(T1_BASE, multiplier, T1_MAX);
            assertTrue(result.getValue() <= 1.5d,
                    "T1 exceeded 1.5 at multiplier " + multiplier + ": " + result.getValue());
        }
    }

    @Test
    void t1ReportsCapWhenProductWouldExceedCeiling() {
        EffectiveWeightCalculator.EffectiveWeight result =
                calculator.resolve(T1_BASE, 2.0d, T1_MAX);
        assertEquals(1.5d, result.getValue(), 1e-9);
        assertEquals(EffectiveWeightCalculator.DecisionTerm.CAP, result.getDecidedBy());
    }

    @Test
    void t1ReportsProductWhenProductStaysUnderCeiling() {
        EffectiveWeightCalculator.EffectiveWeight result =
                calculator.resolve(T1_BASE, 1.2d, T1_MAX);
        assertEquals(1.2d, result.getValue(), 1e-9);
        assertEquals(EffectiveWeightCalculator.DecisionTerm.PRODUCT, result.getDecidedBy());
    }

    @Test
    void tiersAreStrictlyOrderedAtEqualMultiplier() {
        double multiplier = 1.0d;
        double t3 = calculator.resolve(T3_BASE, multiplier, T3_MAX).getValue();
        double t2 = calculator.resolve(T2_BASE, multiplier, T2_MAX).getValue();
        double t1 = calculator.resolve(T1_BASE, multiplier, T1_MAX).getValue();
        assertTrue(t3 > t2, "T3 must exceed T2: " + t3 + " vs " + t2);
        assertTrue(t2 > t1, "T2 must exceed T1: " + t2 + " vs " + t1);
    }

    @Test
    void rejectsNaNMultiplier() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.resolve(T3_BASE, Double.NaN, T3_MAX));
        assertEquals(WeightValidationException.CODE_NON_FINITE_MULTIPLIER, ex.getCode());
        assertEquals("runtimeMultiplier", ex.getField());
    }

    @Test
    void rejectsInfiniteMultiplier() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.resolve(T3_BASE, Double.POSITIVE_INFINITY, T3_MAX));
        assertEquals(WeightValidationException.CODE_NON_FINITE_MULTIPLIER, ex.getCode());
    }

    @Test
    void rejectsNegativeMultiplier() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.resolve(T3_BASE, -1.0d, T3_MAX));
        assertEquals(WeightValidationException.CODE_NEGATIVE_MULTIPLIER, ex.getCode());
    }

    @Test
    void rejectsNegativeBase() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.resolve(-1.0d, 1.0d, T3_MAX));
        assertEquals(WeightValidationException.CODE_NEGATIVE_BASE, ex.getCode());
    }

    @Test
    void rejectsNonFiniteCap() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.resolve(T3_BASE, 1.0d, Double.NaN));
        assertEquals(WeightValidationException.CODE_NON_FINITE_CAP, ex.getCode());
    }
}
