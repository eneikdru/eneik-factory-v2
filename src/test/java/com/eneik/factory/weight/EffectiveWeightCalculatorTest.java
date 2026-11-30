package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for {@link EffectiveWeightCalculator}.
 *
 * <p>Floating-point comparisons use an explicit tolerance (ENGINEERING_INVARIANTS_CHARTER §5)
 * so the outcome is reproducible across JVMs and JSON round-trips.
 */
class EffectiveWeightCalculatorTest {

    private static final double EPSILON = 1e-9d;

    @Test
    void t3WithMultiplierTwoIsCappedAtEight() {
        EffectiveWeightCalculator.Resolution r =
                EffectiveWeightCalculator.resolve(Tier.T3, 2.0d);
        assertEquals(8.0d, r.effectiveWeight(), EPSILON);
        assertEquals(EffectiveWeightCalculator.DecidingTerm.CAP, r.decidedBy());
    }

    @Test
    void t1NeverExceedsHardCeilingUnderAnyAcceptedMultiplier() {
        double[] multipliers = {0.0d, 0.5d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d};
        for (double m : multipliers) {
            EffectiveWeightCalculator.Resolution r =
                    EffectiveWeightCalculator.resolve(Tier.T1, m);
            assertTrue(r.effectiveWeight() <= 1.5d + EPSILON,
                    "T1 exceeded hard ceiling at multiplier " + m);
        }
    }

    @Test
    void t1AtMultiplierOneIsDecidedByProduct() {
        EffectiveWeightCalculator.Resolution r =
                EffectiveWeightCalculator.resolve(Tier.T1, 1.0d);
        assertEquals(1.0d, r.effectiveWeight(), EPSILON);
        assertEquals(EffectiveWeightCalculator.DecidingTerm.PRODUCT, r.decidedBy());
    }

    @Test
    void t1AtMultiplierTwoIsDecidedByCap() {
        EffectiveWeightCalculator.Resolution r =
                EffectiveWeightCalculator.resolve(Tier.T1, 2.0d);
        assertEquals(1.5d, r.effectiveWeight(), EPSILON);
        assertEquals(EffectiveWeightCalculator.DecidingTerm.CAP, r.decidedBy());
    }

    @Test
    void negativeMultiplierIsRejectedWithCodedError() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> EffectiveWeightCalculator.resolve(Tier.T2, -0.1d));
        assertEquals(WeightValidationException.Code.MULTIPLIER_NEGATIVE, ex.code());
    }

    @Test
    void nanMultiplierIsRejectedWithCodedError() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> EffectiveWeightCalculator.resolve(Tier.T2, Double.NaN));
        assertEquals(WeightValidationException.Code.MULTIPLIER_NOT_A_NUMBER, ex.code());
    }

    @Test
    void infiniteMultiplierIsRejectedWithCodedError() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> EffectiveWeightCalculator.resolve(Tier.T2, Double.POSITIVE_INFINITY));
        assertEquals(WeightValidationException.Code.MULTIPLIER_NOT_FINITE, ex.code());
    }

    @Test
    void equalMultipliersProduceStrictTierOrdering() {
        double m = 1.0d;
        double t3 = EffectiveWeightCalculator.resolve(Tier.T3, m).effectiveWeight();
        double t2 = EffectiveWeightCalculator.resolve(Tier.T2, m).effectiveWeight();
        double t1 = EffectiveWeightCalculator.resolve(Tier.T1, m).effectiveWeight();
        assertTrue(t3 > t2, "T3 must exceed T2");
        assertTrue(t2 > t1, "T2 must exceed T1");
    }
}
