package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Example-based unit tests pinning the concrete base weights and ceilings declared by
 * the weighted pattern engine, plus the null-guard on the calculator contract.
 */
class WeightCalculatorTest {

    private final WeightCalculator calculator = new WeightCalculator();

    @Test
    @DisplayName("tier base weights and ceilings match the declared hierarchy")
    void tierConstantsMatchHierarchy() {
        assertEquals(1.0d, Tier.T1.baseWeight(), 0.0d);
        assertEquals(1.5d, Tier.T1.ceiling(), 0.0d);
        assertEquals(2.5d, Tier.T2.baseWeight(), 0.0d);
        assertEquals(4.0d, Tier.T2.ceiling(), 0.0d);
        assertEquals(5.0d, Tier.T3.baseWeight(), 0.0d);
        assertEquals(8.0d, Tier.T3.ceiling(), 0.0d);
    }

    @Test
    @DisplayName("a neutral multiplier yields the base weight")
    void neutralMultiplierYieldsBaseWeight() {
        assertEquals(1.0d, calculator.effectiveWeight(Tier.T1, 1.0d), 1e-9d);
        assertEquals(2.5d, calculator.effectiveWeight(Tier.T2, 1.0d), 1e-9d);
        assertEquals(5.0d, calculator.effectiveWeight(Tier.T3, 1.0d), 1e-9d);
    }

    @Test
    @DisplayName("a saturating multiplier clamps exactly to the ceiling")
    void saturatingMultiplierClampsToCeiling() {
        assertEquals(1.5d, calculator.effectiveWeight(Tier.T1, 100.0d), 1e-9d);
        assertEquals(4.0d, calculator.effectiveWeight(Tier.T2, 100.0d), 1e-9d);
        assertEquals(8.0d, calculator.effectiveWeight(Tier.T3, 100.0d), 1e-9d);
    }

    @Test
    @DisplayName("a null tier is rejected rather than silently defaulted")
    void nullTierIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> calculator.effectiveWeight(null, 1.0d));
    }
}
