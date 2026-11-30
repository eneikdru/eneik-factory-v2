package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class EffectiveWeightCalculatorTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void t3WithMultiplierTwoIsCappedAtEight() {
        EffectiveWeight result = calculator.resolve(Tier.T3, new BigDecimal("2.0"));
        assertEquals(0, new BigDecimal("8.0").compareTo(result.value()));
        assertEquals(EffectiveWeight.DecidedBy.CAP, result.decidedBy());
    }

    @Test
    void t1NeverExceedsHardCeiling() {
        BigDecimal[] multipliers = {
                new BigDecimal("0"),
                new BigDecimal("0.5"),
                new BigDecimal("1.0"),
                new BigDecimal("1.5"),
                new BigDecimal("2.0"),
                new BigDecimal("100.0"),
                new BigDecimal("1000000.0")
        };
        for (BigDecimal multiplier : multipliers) {
            EffectiveWeight result = calculator.resolve(Tier.T1, multiplier);
            assertTrue(result.value().compareTo(EffectiveWeightCalculator.T1_HARD_CEILING) <= 0,
                    "T1 exceeded 1.5 for multiplier " + multiplier + ": " + result.value());
        }
    }

    @Test
    void t1CapIsReportedAsDecidingTerm() {
        EffectiveWeight result = calculator.resolve(Tier.T1, new BigDecimal("2.0"));
        assertEquals(0, new BigDecimal("1.5").compareTo(result.value()));
        assertEquals(EffectiveWeight.DecidedBy.CAP, result.decidedBy());
    }

    @Test
    void productDecidesWhenBelowCap() {
        EffectiveWeight result = calculator.resolve(Tier.T2, new BigDecimal("1.0"));
        assertEquals(0, new BigDecimal("2.5").compareTo(result.value()));
        assertEquals(EffectiveWeight.DecidedBy.PRODUCT, result.decidedBy());
    }

    @Test
    void equalMultipliersPreserveStrictTierOrdering() {
        BigDecimal multiplier = new BigDecimal("1.0");
        BigDecimal t3 = calculator.resolve(Tier.T3, multiplier).value();
        BigDecimal t2 = calculator.resolve(Tier.T2, multiplier).value();
        BigDecimal t1 = calculator.resolve(Tier.T1, multiplier).value();
        assertTrue(t3.compareTo(t2) > 0, "T3 must be greater than T2");
        assertTrue(t2.compareTo(t1) > 0, "T2 must be greater than T1");
    }

    @Test
    void negativeMultiplierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.resolve(Tier.T3, new BigDecimal("-1.0")));
        assertEquals(WeightValidationException.Code.NEGATIVE_MULTIPLIER, ex.code());
    }

    @Test
    void nullMultiplierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.resolve(Tier.T3, null));
        assertEquals(WeightValidationException.Code.NULL_MULTIPLIER, ex.code());
    }

    @Test
    void nullTierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.resolve(null, new BigDecimal("1.0")));
        assertEquals(WeightValidationException.Code.NULL_TIER, ex.code());
    }

    @Test
    void nonFiniteMultiplierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.resolve(Tier.T3, new BigDecimal("NaN")));
        assertEquals(WeightValidationException.Code.NON_FINITE_MULTIPLIER, ex.code());
    }
}
