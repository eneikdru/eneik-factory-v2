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
    void t1NeverExceedsCeilingEvenWithHugeMultiplier() {
        BigDecimal result = calculator.compute(Tier.T1, new BigDecimal("1e9"));
        assertEquals(0, new BigDecimal("1.5").compareTo(result));
    }

    @Test
    void t1WithDoubleHugeMultiplierNeverExceedsCeiling() {
        BigDecimal result = calculator.compute(Tier.T1, 1e9d);
        assertEquals(0, new BigDecimal("1.5").compareTo(result));
    }

    @Test
    void t2IsClampedToItsOwnCeiling() {
        BigDecimal result = calculator.compute(Tier.T2, new BigDecimal("100"));
        assertEquals(0, new BigDecimal("4.0").compareTo(result));
    }

    @Test
    void belowCeilingIsReturnedUnclamped() {
        BigDecimal result = calculator.compute(Tier.T3, new BigDecimal("1.2"));
        assertEquals(0, new BigDecimal("6.0").compareTo(result));
    }

    @Test
    void negativeMultiplierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T3, new BigDecimal("-1")));
        assertEquals(WeightValidationError.NEGATIVE_MULTIPLIER, ex.error());
    }

    @Test
    void missingMultiplierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T3, (BigDecimal) null));
        assertEquals(WeightValidationError.MISSING_MULTIPLIER, ex.error());
    }

    @Test
    void missingTierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, new BigDecimal("1")));
        assertEquals(WeightValidationError.MISSING_TIER, ex.error());
    }

    @Test
    void repeatedComputationIsBitIdentical() {
        BigDecimal first = calculator.compute(Tier.T3, new BigDecimal("1.3333333333"));
        BigDecimal second = calculator.compute(Tier.T3, new BigDecimal("1.3333333333"));
        assertEquals(first, second);
        assertEquals(first.toPlainString(), second.toPlainString());
    }
}
