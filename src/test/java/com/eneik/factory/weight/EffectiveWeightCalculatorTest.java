package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EffectiveWeightCalculatorTest {

    private static final double EPSILON = 1e-9d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void t3ProductAboveCapIsClampedToCap() {
        EffectiveWeightCalculator.Resolution result = calculator.resolve(5.0d, 8.0d, 2.0d);
        assertEquals(8.0d, result.effectiveWeight(), EPSILON);
        assertEquals(EffectiveWeightCalculator.DecisionTerm.CAP, result.decidedBy());
    }

    @Test
    void t3ProductBelowCapIsProduct() {
        EffectiveWeightCalculator.Resolution result = calculator.resolve(5.0d, 8.0d, 1.2d);
        assertEquals(6.0d, result.effectiveWeight(), EPSILON);
        assertEquals(EffectiveWeightCalculator.DecisionTerm.PRODUCT, result.decidedBy());
    }

    @Test
    void t1NeverExceedsHardCeilingUnderAnyAcceptedMultiplier() {
        double[] multipliers = {0.0d, 0.5d, 1.0d, 1.4d, 1.5d, 1.6d, 2.0d, 10.0d, 1_000.0d};
        for (double multiplier : multipliers) {
            EffectiveWeightCalculator.Resolution result = calculator.resolve(Tier.T1, multiplier);
            assertTrue(result.effectiveWeight() <= 1.5d + EPSILON,
                    "T1 exceeded 1.5 at multiplier " + multiplier + ": " + result.effectiveWeight());
        }
    }

    @Test
    void t1CapDecisionIsReportedWhenCeilingDecides() {
        EffectiveWeightCalculator.Resolution result = calculator.resolve(Tier.T1, 2.0d);
        assertEquals(1.5d, result.effectiveWeight(), EPSILON);
        assertEquals(EffectiveWeightCalculator.DecisionTerm.CAP, result.decidedBy());
    }

    @Test
    void tiersAreStrictlyOrderedAtEqualMultiplier() {
        double multiplier = 1.0d;
        double t3 = calculator.resolve(Tier.T3, multiplier).effectiveWeight();
        double t2 = calculator.resolve(Tier.T2, multiplier).effectiveWeight();
        double t1 = calculator.resolve(Tier.T1, multiplier).effectiveWeight();
        assertTrue(t3 > t2, "T3 must be greater than T2");
        assertTrue(t2 > t1, "T2 must be greater than T1");
    }

    @Test
    void tiersRemainStrictlyOrderedAtHighEqualMultiplier() {
        double multiplier = 100.0d;
        double t3 = calculator.resolve(Tier.T3, multiplier).effectiveWeight();
        double t2 = calculator.resolve(Tier.T2, multiplier).effectiveWeight();
        double t1 = calculator.resolve(Tier.T1, multiplier).effectiveWeight();
        assertTrue(t3 > t2, "T3 must be greater than T2 even at the cap");
        assertTrue(t2 > t1, "T2 must be greater than T1 even at the cap");
    }

    @Test
    void negativeMultiplierIsRejectedWithCodedError() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.resolve(5.0d, 8.0d, -1.0d));
        assertEquals(WeightValidationException.Code.NEGATIVE_INPUT, ex.code());
    }

    @Test
    void nanMultiplierIsRejectedWithCodedError() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.resolve(5.0d, 8.0d, Double.NaN));
        assertEquals(WeightValidationException.Code.NON_NUMERIC_INPUT, ex.code());
    }

    @Test
    void infiniteMultiplierIsRejectedWithCodedError() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.resolve(5.0d, 8.0d, Double.POSITIVE_INFINITY));
        assertEquals(WeightValidationException.Code.NON_FINITE_INPUT, ex.code());
    }

    @Test
    void negativeBaseWeightIsRejectedWithCodedError() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.resolve(-5.0d, 8.0d, 1.0d));
        assertEquals(WeightValidationException.Code.NEGATIVE_INPUT, ex.code());
    }

    @Test
    void negativeMaxWeightIsRejectedWithCodedError() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.resolve(5.0d, -8.0d, 1.0d));
        assertEquals(WeightValidationException.Code.NEGATIVE_INPUT, ex.code());
    }

    @Test
    void nullTierIsRejectedWithCodedError() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.resolve((Tier) null, 1.0d));
        assertEquals(WeightValidationException.Code.MISSING_TIER, ex.code());
    }
}
