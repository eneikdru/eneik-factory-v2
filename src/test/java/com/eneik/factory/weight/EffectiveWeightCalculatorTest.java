package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the effective-weight clamp. The central claim under
 * test is that T1 can never exceed 1.5 under any runtime multiplier.
 */
class EffectiveWeightCalculatorTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void t1NeverExceedsCeilingUnderAnyMultiplier() {
        double[] multipliers = {0.0, 0.5, 1.0, 1.5, 2.0, 10.0, 1_000.0, Double.MAX_VALUE};
        for (double multiplier : multipliers) {
            double effective = calculator.compute(Tier.T1, multiplier);
            assertTrue(effective <= 1.5,
                    "T1 exceeded 1.5 at multiplier " + multiplier + ": " + effective);
        }
    }

    @Test
    void tierOrderingHoldsAtUnitMultiplier() {
        double t1 = calculator.compute(Tier.T1, 1.0);
        double t2 = calculator.compute(Tier.T2, 1.0);
        double t3 = calculator.compute(Tier.T3, 1.0);
        assertTrue(t1 < t2, "T1 must rank below T2");
        assertTrue(t2 < t3, "T2 must rank below T3");
    }

    @Test
    void clampsAtCeiling() {
        assertEquals(Tier.T3.ceiling(), calculator.compute(Tier.T3, 100.0), 1e-9);
        assertEquals(Tier.T2.ceiling(), calculator.compute(Tier.T2, 100.0), 1e-9);
    }

    @Test
    void rejectsInvalidMultipliers() {
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, -1.0));
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, null));
        assertThrows(WeightValidationException.class, () -> calculator.compute(null, 1.0));
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, Double.NaN));
    }
}
