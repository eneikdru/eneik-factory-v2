package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class EffectiveWeightCalculatorTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void t3WithLargeMultiplierIsClampedToCeiling() {
        assertEquals(8.0d, calculator.compute(Tier.T3, 10.0d), 0.0d);
    }

    @Test
    void t1NeverExceedsHardCeilingEvenWithHugeMultiplier() {
        assertEquals(1.5d, calculator.compute(Tier.T1, 1.0e9d), 0.0d);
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
    void zeroMultiplierYieldsZero() {
        assertEquals(0.0d, calculator.compute(Tier.T3, 0.0d), 0.0d);
    }

    @Test
    void negativeMultiplierRaisesTypedValidationError() {
        WeightValidationException ex =
                assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T3, -1.0d));
        assertEquals("multiplier", ex.field());
    }

    @Test
    void missingMultiplierRaisesTypedValidationError() {
        WeightValidationException ex =
                assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T3, null));
        assertEquals("multiplier", ex.field());
    }

    @Test
    void missingTierRaisesTypedValidationError() {
        WeightValidationException ex =
                assertThrows(WeightValidationException.class, () -> calculator.compute(null, 1.0d));
        assertEquals("tier", ex.field());
    }

    @Test
    void nonFiniteMultiplierRaisesTypedValidationError() {
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T3, Double.NaN));
        assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T3, Double.POSITIVE_INFINITY));
    }

    @Test
    void resolveReportsCapWhenProductExceedsCeiling() {
        EffectiveWeight resolved = calculator.resolve(Tier.T3, 2.0d);
        assertEquals(8.0d, resolved.value(), 0.0d);
        assertEquals(EffectiveWeight.DecidingTerm.CAP, resolved.decidingTerm());
        assertEquals(Tier.T3, resolved.tier());
        assertEquals(2.0d, resolved.multiplier(), 0.0d);
    }

    @Test
    void resolveReportsProductWhenBelowCeiling() {
        EffectiveWeight resolved = calculator.resolve(Tier.T2, 1.0d);
        assertEquals(2.5d, resolved.value(), 0.0d);
        assertEquals(EffectiveWeight.DecidingTerm.PRODUCT, resolved.decidingTerm());
    }

    @Test
    void t1ResolveNeverExceedsHardCeilingAndReportsCap() {
        EffectiveWeight resolved = calculator.resolve(Tier.T1, 1.0e9d);
        assertEquals(1.5d, resolved.value(), 0.0d);
        assertEquals(EffectiveWeight.DecidingTerm.CAP, resolved.decidingTerm());
    }

    @Test
    void equalMultipliersKeepStrictTierOrdering() {
        double multiplier = 1.0d;
        double t3 = calculator.resolve(Tier.T3, multiplier).value();
        double t2 = calculator.resolve(Tier.T2, multiplier).value();
        double t1 = calculator.resolve(Tier.T1, multiplier).value();
        org.junit.jupiter.api.Assertions.assertTrue(t3 > t2, "T3 must exceed T2");
        org.junit.jupiter.api.Assertions.assertTrue(t2 > t1, "T2 must exceed T1");
    }

    @Test
    void resolveRejectsInvalidMultiplierWithTypedError() {
        assertThrows(WeightValidationException.class, () -> calculator.resolve(Tier.T3, -1.0d));
        assertThrows(WeightValidationException.class, () -> calculator.resolve(Tier.T3, Double.NaN));
        assertThrows(WeightValidationException.class,
                () -> calculator.resolve(Tier.T3, Double.POSITIVE_INFINITY));
        assertThrows(WeightValidationException.class, () -> calculator.resolve(Tier.T3, null));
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
