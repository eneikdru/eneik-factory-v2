package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EffectiveWeightCalculatorTest {

    private final EffectiveWeightCalculator calculator =
            new EffectiveWeightCalculator(TierTable.DEFAULT);

    @Test
    void t3WithMultiplierTwoIsCappedAtEight() {
        EffectiveWeightCalculator.Resolution r = calculator.resolve(Tier.T3, 2.0d);
        assertEquals(8.0d, r.effectiveWeight(), 1e-9);
        assertEquals(EffectiveWeightCalculator.DecidingTerm.CAP, r.decidingTerm());
    }

    @Test
    void t1NeverExceedsHardCeiling() {
        double[] multipliers = {0.0d, 0.5d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d};
        for (double m : multipliers) {
            EffectiveWeightCalculator.Resolution r = calculator.resolve(Tier.T1, m);
            assertTrue(r.effectiveWeight() <= 1.5d,
                    "T1 exceeded hard ceiling for multiplier " + m + ": " + r.effectiveWeight());
        }
    }

    @Test
    void t1ReportsCapWhenCeilingDecides() {
        EffectiveWeightCalculator.Resolution r = calculator.resolve(Tier.T1, 2.0d);
        assertEquals(1.5d, r.effectiveWeight(), 1e-9);
        assertEquals(EffectiveWeightCalculator.DecidingTerm.CAP, r.decidingTerm());
    }

    @Test
    void t1ReportsProductWhenProductDecides() {
        EffectiveWeightCalculator.Resolution r = calculator.resolve(Tier.T1, 1.0d);
        assertEquals(1.0d, r.effectiveWeight(), 1e-9);
        assertEquals(EffectiveWeightCalculator.DecidingTerm.PRODUCT, r.decidingTerm());
    }

    @Test
    void equalMultipliersProduceStrictTierOrdering() {
        double m = 1.0d;
        double t3 = calculator.effectiveWeight(Tier.T3, m);
        double t2 = calculator.effectiveWeight(Tier.T2, m);
        double t1 = calculator.effectiveWeight(Tier.T1, m);
        assertTrue(t3 > t2, "T3 must exceed T2");
        assertTrue(t2 > t1, "T2 must exceed T1");
    }

    @Test
    void rejectsNaNMultiplier() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.resolve(Tier.T3, Double.NaN));
        assertEquals(WeightValidationException.Code.MULTIPLIER_NOT_A_NUMBER, ex.code());
    }

    @Test
    void rejectsInfiniteMultiplier() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.resolve(Tier.T3, Double.POSITIVE_INFINITY));
        assertEquals(WeightValidationException.Code.MULTIPLIER_NOT_FINITE, ex.code());
    }

    @Test
    void rejectsNegativeMultiplier() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.resolve(Tier.T3, -1.0d));
        assertEquals(WeightValidationException.Code.MULTIPLIER_NEGATIVE, ex.code());
    }
}
