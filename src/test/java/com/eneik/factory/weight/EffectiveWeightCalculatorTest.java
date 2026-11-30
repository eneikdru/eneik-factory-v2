package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EffectiveWeightCalculatorTest {

    private static final double EPSILON = 1e-9d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void t3BaseTimesTwoIsCappedAtEight() {
        EffectiveWeight result = calculator.resolve(Tier.T3, 2.0d);
        assertEquals(8.0d, result.value(), EPSILON);
        assertEquals(EffectiveWeight.DecidingTerm.CAP, result.decidedBy());
    }

    @Test
    void t1NeverExceedsHardCeiling() {
        double[] multipliers = {0.0d, 0.5d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d};
        for (double multiplier : multipliers) {
            EffectiveWeight result = calculator.resolve(Tier.T1, multiplier);
            assertTrue(result.value() <= 1.5d + EPSILON,
                    "T1 exceeded 1.5 for multiplier " + multiplier + ": " + result.value());
        }
    }

    @Test
    void t1CapIsReportedAsDecidingTerm() {
        EffectiveWeight result = calculator.resolve(Tier.T1, 2.0d);
        assertEquals(1.5d, result.value(), EPSILON);
        assertEquals(EffectiveWeight.DecidingTerm.CAP, result.decidedBy());
    }

    @Test
    void productBelowCapIsReportedAsDecidingTerm() {
        EffectiveWeight result = calculator.resolve(Tier.T3, 1.0d);
        assertEquals(5.0d, result.value(), EPSILON);
        assertEquals(EffectiveWeight.DecidingTerm.PRODUCT, result.decidedBy());
    }

    @Test
    void rejectsNegativeMultiplier() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.resolve(Tier.T2, -1.0d));
        assertEquals(WeightValidationException.Code.MULTIPLIER_NEGATIVE, ex.code());
    }

    @Test
    void rejectsNaNMultiplier() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.resolve(Tier.T2, Double.NaN));
        assertEquals(WeightValidationException.Code.MULTIPLIER_NOT_A_NUMBER, ex.code());
    }

    @Test
    void rejectsInfiniteMultiplier() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.resolve(Tier.T2, Double.POSITIVE_INFINITY));
        assertEquals(WeightValidationException.Code.MULTIPLIER_NOT_FINITE, ex.code());
    }

    @Test
    void equalMultipliersPreserveStrictTierOrdering() {
        double multiplier = 1.0d;
        double t3 = calculator.resolve(Tier.T3, multiplier).value();
        double t2 = calculator.resolve(Tier.T2, multiplier).value();
        double t1 = calculator.resolve(Tier.T1, multiplier).value();
        assertTrue(t3 > t2, "T3 must exceed T2");
        assertTrue(t2 > t1, "T2 must exceed T1");
    }
}
