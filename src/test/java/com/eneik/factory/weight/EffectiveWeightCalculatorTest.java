package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EffectiveWeightCalculatorTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void t3WithLargeMultiplierIsClampedToCeiling() {
        assertEquals(8.0d, calculator.compute(Tier.T3, 10.0d), 0.0d);
    }

    @Test
    void t3BaseFiveMultiplierTwoIsCappedAtEight() {
        EffectiveWeightResolution resolution = calculator.resolve(Tier.T3, 2.0d);
        assertEquals(8.0d, resolution.effectiveWeight(), 0.0d);
        assertEquals(10.0d, resolution.rawProduct(), 0.0d);
        assertEquals(EffectiveWeightResolution.DecidingTerm.CAP, resolution.decidedBy());
    }

    @Test
    void t1NeverExceedsHardCeilingEvenWithHugeMultiplier() {
        assertEquals(1.5d, calculator.compute(Tier.T1, 1.0e9d), 0.0d);
    }

    @Test
    void t1CapIsReportedAsDecidingTerm() {
        EffectiveWeightResolution resolution = calculator.resolve(Tier.T1, 100.0d);
        assertEquals(1.5d, resolution.effectiveWeight(), 0.0d);
        assertEquals(EffectiveWeightResolution.DecidingTerm.CAP, resolution.decidedBy());
    }

    @Test
    void t2IsClampedToItsOwnCeiling() {
        assertEquals(4.0d, calculator.compute(Tier.T2, 100.0d), 0.0d);
    }

    @Test
    void belowCeilingReturnsRawProduct() {
        assertEquals(2.5d, calculator.compute(Tier.T2, 1.0d), 0.0d);
        assertEquals(5.0d, calculator.compute(Tier.T3, 1.0d), 0.0d);
        assertEquals(1.0d, calculator.compute(Tier.T1, 1.0d), 0.0d);
    }

    @Test
    void belowCeilingReportsProductAsDecidingTerm() {
        EffectiveWeightResolution resolution = calculator.resolve(Tier.T2, 1.0d);
        assertEquals(2.5d, resolution.effectiveWeight(), 0.0d);
        assertEquals(EffectiveWeightResolution.DecidingTerm.PRODUCT, resolution.decidedBy());
    }

    @Test
    void zeroMultiplierYieldsZero() {
        assertEquals(0.0d, calculator.compute(Tier.T3, 0.0d), 0.0d);
    }

    @Test
    void equalMultipliersKeepTiersStrictlyOrdered() {
        double multiplier = 1.0d;
        double t3 = calculator.compute(Tier.T3, multiplier);
        double t2 = calculator.compute(Tier.T2, multiplier);
        double t1 = calculator.compute(Tier.T1, multiplier);
        assertTrue(t3 > t2, "T3 must exceed T2");
        assertTrue(t2 > t1, "T2 must exceed T1");
    }

    @Test
    void negativeMultiplierRaisesTypedValidationError() {
        WeightValidationException ex =
                assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T3, -1.0d));
        assertEquals("multiplier", ex.field());
        assertEquals(WeightValidationException.CODE_MULTIPLIER_NEGATIVE, ex.code());
    }

    @Test
    void missingMultiplierRaisesTypedValidationError() {
        WeightValidationException ex =
                assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T3, null));
        assertEquals("multiplier", ex.field());
        assertEquals(WeightValidationException.CODE_MULTIPLIER_NULL, ex.code());
    }

    @Test
    void missingTierRaisesTypedValidationError() {
        WeightValidationException ex =
                assertThrows(WeightValidationException.class, () -> calculator.compute(null, 1.0d));
        assertEquals("tier", ex.field());
        assertEquals(WeightValidationException.CODE_TIER_NULL, ex.code());
    }

    @Test
    void nonFiniteMultiplierRaisesTypedValidationError() {
        WeightValidationException nan =
                assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T3, Double.NaN));
        assertEquals(WeightValidationException.CODE_MULTIPLIER_NOT_FINITE, nan.code());

        WeightValidationException inf = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T3, Double.POSITIVE_INFINITY));
        assertEquals(WeightValidationException.CODE_MULTIPLIER_NOT_FINITE, inf.code());
    }

    @Test
    void repeatedComputationIsBitIdentical() {
        double first = calculator.compute(Tier.T3, 10.0d);
        double second = calculator.compute(Tier.T3, 10.0d);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));

        double firstRaw = calculator.compute(Tier.T2, 1.3d);
        double secondRaw = calculator.compute(Tier.T2, 1.3d);
        assertEquals(Double.doubleToLongBits(firstRaw), Double.doubleToLongBits(secondRaw));
    }
}
