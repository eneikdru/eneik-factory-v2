package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class EffectiveWeightCalculatorTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    @DisplayName("T3 with base 5.0 and multiplier 10 is clamped to 8.0")
    void t3IsClampedToCeiling() {
        BigDecimal result = calculator.compute(Tier.T3, new BigDecimal("10"));
        assertEquals(0, new BigDecimal("8.0").compareTo(result));
    }

    @Test
    @DisplayName("T1 never exceeds 1.5, even with multiplier 1e9")
    void t1NeverExceedsCeiling() {
        BigDecimal result = calculator.compute(Tier.T1, new BigDecimal("1e9"));
        assertEquals(0, new BigDecimal("1.5").compareTo(result));
        assertTrue(result.compareTo(Tier.T1.ceiling()) <= 0);
    }

    @Test
    @DisplayName("T2 with base 2.5 and multiplier 1 stays at 2.5")
    void t2BelowCeilingIsNotClamped() {
        BigDecimal result = calculator.compute(Tier.T2, new BigDecimal("1"));
        assertEquals(0, new BigDecimal("2.5").compareTo(result));
    }

    @Test
    @DisplayName("T3 with base 5.0 and multiplier 1 stays at 5.0")
    void t3BelowCeilingIsNotClamped() {
        BigDecimal result = calculator.compute(Tier.T3, new BigDecimal("1"));
        assertEquals(0, new BigDecimal("5.0").compareTo(result));
    }

    @Test
    @DisplayName("Negative multiplier raises a typed validation error")
    void negativeMultiplierIsRejected() {
        InvalidWeightInputException ex = assertThrows(
                InvalidWeightInputException.class,
                () -> calculator.compute(Tier.T3, new BigDecimal("-1")));
        assertEquals("multiplier", ex.field());
    }

    @Test
    @DisplayName("Missing multiplier raises a typed validation error")
    void missingMultiplierIsRejected() {
        InvalidWeightInputException ex = assertThrows(
                InvalidWeightInputException.class,
                () -> calculator.compute(Tier.T3, (BigDecimal) null));
        assertEquals("multiplier", ex.field());
    }

    @Test
    @DisplayName("Missing tier raises a typed validation error")
    void missingTierIsRejected() {
        InvalidWeightInputException ex = assertThrows(
                InvalidWeightInputException.class,
                () -> calculator.compute(null, new BigDecimal("1")));
        assertEquals("tier", ex.field());
    }

    @Test
    @DisplayName("Blank or unparseable multiplier text raises a typed validation error")
    void unparseableMultiplierTextIsRejected() {
        assertThrows(InvalidWeightInputException.class, () -> calculator.compute(Tier.T1, "  "));
        assertThrows(InvalidWeightInputException.class, () -> calculator.compute(Tier.T1, "abc"));
        assertThrows(InvalidWeightInputException.class, () -> calculator.compute(Tier.T1, (String) null));
    }

    @Test
    @DisplayName("Same inputs computed twice are bit-identical")
    void computationIsDeterministic() {
        BigDecimal first = calculator.compute(Tier.T3, new BigDecimal("1.37"));
        BigDecimal second = calculator.compute(Tier.T3, new BigDecimal("1.37"));
        assertEquals(first, second);
        assertEquals(first.toPlainString(), second.toPlainString());
    }

    @Test
    @DisplayName("Every tier respects its own ceiling for a wide range of multipliers")
    void everyTierRespectsItsCeiling() {
        BigDecimal[] multipliers = {
            new BigDecimal("0"),
            new BigDecimal("0.5"),
            new BigDecimal("1"),
            new BigDecimal("1.5"),
            new BigDecimal("2"),
            new BigDecimal("100"),
            new BigDecimal("1e9")
        };
        for (Tier tier : Tier.values()) {
            for (BigDecimal multiplier : multipliers) {
                BigDecimal result = calculator.compute(tier, multiplier);
                assertTrue(
                        result.compareTo(tier.ceiling()) <= 0,
                        tier + " escaped its ceiling with multiplier " + multiplier);
            }
        }
    }
}
