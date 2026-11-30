package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EffectiveWeightCalculatorTest {

    private static final double EPSILON = 1e-9d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void t3WithMultiplierTwoIsCappedAtEight() {
        EffectiveWeight result = calculator.resolve(Tier.T3, 2.0d);
        assertEquals(8.0d, result.value(), EPSILON);
        assertEquals(EffectiveWeight.DecidedBy.CAP, result.decidedBy());
    }

    @Test
    void t1NeverExceedsHardCeiling() {
        double[] multipliers = {0.0d, 0.5d, 1.0d, 1.5d, 2.0d, 10.0d, 1000.0d};
        for (double m : multipliers) {
            EffectiveWeight result = calculator.resolve(Tier.T1, m);
            assertTrue(result.value() <= 1.5d + EPSILON,
                    "T1 exceeded 1.5 for multiplier " + m + ": " + result.value());
        }
        EffectiveWeight capped = calculator.resolve(Tier.T1, 2.0d);
        assertEquals(1.5d, capped.value(), EPSILON);
        assertEquals(EffectiveWeight.DecidedBy.CAP, capped.decidedBy());
    }

    @Test
    void productDecidesWhenBelowCap() {
        EffectiveWeight result = calculator.resolve(Tier.T2, 1.0d);
        assertEquals(2.5d, result.value(), EPSILON);
        assertEquals(EffectiveWeight.DecidedBy.PRODUCT, result.decidedBy());
    }

    @Test
    void equalMultipliersProduceStrictTierOrdering() {
        double m = 1.0d;
        double t3 = calculator.resolve(Tier.T3, m).value();
        double t2 = calculator.resolve(Tier.T2, m).value();
        double t1 = calculator.resolve(Tier.T1, m).value();
        assertTrue(t3 > t2, "T3 must exceed T2");
        assertTrue(t2 > t1, "T2 must exceed T1");
    }

    @Test
    void negativeMultiplierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.resolve(Tier.T3, -1.0d));
        assertEquals(WeightValidationException.Code.NEGATIVE_MULTIPLIER, ex.code());
    }

    @Test
    void nanMultiplierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.resolve(Tier.T3, Double.NaN));
        assertEquals(WeightValidationException.Code.NON_NUMERIC_MULTIPLIER, ex.code());
    }

    @Test
    void infiniteMultiplierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.resolve(Tier.T3, Double.POSITIVE_INFINITY));
        assertEquals(WeightValidationException.Code.NON_FINITE_MULTIPLIER, ex.code());
    }
}
