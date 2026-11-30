package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EffectiveWeightCalculatorTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator(new TierTable());

    @Test
    void t3WithMultiplierTwoIsCappedAtEight() {
        EffectiveWeightCalculator.Resolution r = calculator.resolve(Tier.T3, 2.0d);
        assertEquals(8.0d, r.effectiveWeight(), 1e-9);
        assertEquals(EffectiveWeightCalculator.DecidedBy.CAP, r.decidedBy());
    }

    @Test
    void t1NeverExceedsHardCeilingUnderAnyAcceptedMultiplier() {
        double[] multipliers = {0.0d, 0.5d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d};
        for (double m : multipliers) {
            EffectiveWeightCalculator.Resolution r = calculator.resolve(Tier.T1, m);
            assertTrue(r.effectiveWeight() <= 1.5d,
                    "T1 exceeded 1.5 at multiplier " + m + ": " + r.effectiveWeight());
        }
    }

    @Test
    void t1ReportsCapWhenProductWouldExceedCeiling() {
        EffectiveWeightCalculator.Resolution r = calculator.resolve(Tier.T1, 2.0d);
        assertEquals(1.5d, r.effectiveWeight(), 1e-9);
        assertEquals(EffectiveWeightCalculator.DecidedBy.CAP, r.decidedBy());
    }

    @Test
    void t1ReportsProductWhenBelowCeiling() {
        EffectiveWeightCalculator.Resolution r = calculator.resolve(Tier.T1, 1.0d);
        assertEquals(1.0d, r.effectiveWeight(), 1e-9);
        assertEquals(EffectiveWeightCalculator.DecidedBy.PRODUCT, r.decidedBy());
    }

    @Test
    void equalMultipliersProduceStrictTierOrdering() {
        double m = 1.0d;
        double t3 = calculator.effectiveWeight(Tier.T3, m);
        double t2 = calculator.effectiveWeight(Tier.T2, m);
        double t1 = calculator.effectiveWeight(Tier.T1, m);
        assertTrue(t3 > t2, "T3 must exceed T2: " + t3 + " vs " + t2);
        assertTrue(t2 > t1, "T2 must exceed T1: " + t2 + " vs " + t1);
    }

    @Test
    void negativeMultiplierIsRejectedWithCodedError() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.resolve(Tier.T3, -1.0d));
        assertEquals(WeightValidationException.Code.MULTIPLIER_NEGATIVE, ex.code());
    }

    @Test
    void nanMultiplierIsRejectedWithCodedError() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.resolve(Tier.T3, Double.NaN));
        assertEquals(WeightValidationException.Code.MULTIPLIER_NOT_A_NUMBER, ex.code());
    }

    @Test
    void infiniteMultiplierIsRejectedWithCodedError() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.resolve(Tier.T3, Double.POSITIVE_INFINITY));
        assertEquals(WeightValidationException.Code.MULTIPLIER_NOT_FINITE, ex.code());
    }
}
