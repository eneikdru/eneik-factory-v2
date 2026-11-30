package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class EffectiveWeightCalculatorTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void t3WithMultiplierTenIsClampedToCeiling() {
        BigDecimal result = calculator.compute(Tier.T3, new BigDecimal("10"));
        assertEquals(0, new BigDecimal("8.0").compareTo(result));
    }

    @Test
    void t1NeverExceedsHardCeilingEvenWithHugeMultiplier() {
        BigDecimal result = calculator.compute(Tier.T1, new BigDecimal("1e9"));
        assertEquals(0, new BigDecimal("1.5").compareTo(result));
    }

    @Test
    void t2IsClampedToItsCeiling() {
        BigDecimal result = calculator.compute(Tier.T2, new BigDecimal("100"));
        assertEquals(0, new BigDecimal("4.0").compareTo(result));
    }

    @Test
    void belowCeilingIsReturnedUnchanged() {
        BigDecimal result = calculator.compute(Tier.T3, new BigDecimal("1"));
        assertEquals(0, new BigDecimal("5.0").compareTo(result));
    }

    @Test
    void negativeMultiplierIsRejected() {
        WeightValidationException ex = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(Tier.T3, new BigDecimal("-1")));
        assertEquals("multiplier", ex.field());
    }

    @Test
    void zeroMultiplierIsRejected() {
        assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(Tier.T3, BigDecimal.ZERO));
    }

    @Test
    void missingMultiplierIsRejected() {
        WeightValidationException ex = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(Tier.T3, (BigDecimal) null));
        assertEquals("multiplier", ex.field());
    }

    @Test
    void missingTierIsRejected() {
        WeightValidationException ex = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(null, new BigDecimal("1")));
        assertEquals("tier", ex.field());
    }

    @Test
    void repeatedComputationIsBitIdentical() {
        BigDecimal first = calculator.compute(Tier.T2, new BigDecimal("1.7"));
        BigDecimal second = calculator.compute(Tier.T2, new BigDecimal("1.7"));
        assertEquals(first, second);
        assertEquals(first.toPlainString(), second.toPlainString());
    }
}
