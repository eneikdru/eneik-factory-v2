package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification suite for the effective-weight clamp.
 *
 * <p>Popper D008: the acceptance criterion is that T1 never exceeds 1.5 under
 * any runtime multiplier. These tests try to break that ceiling with extreme
 * multipliers and assert the clamp holds, and that invalid multipliers are
 * refused rather than silently coerced.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void t1NeverExceedsCeilingUnderAnyMultiplier() {
        double[] multipliers = {0.0, 0.5, 1.0, 1.5, 2.0, 10.0, 1_000.0, Double.MAX_VALUE};
        for (double multiplier : multipliers) {
            double effective = calculator.compute(Tier.T1, multiplier);
            assertTrue(effective <= 1.5,
                    "T1 must never exceed 1.5, got " + effective + " at multiplier " + multiplier);
        }
    }

    @Test
    void t1AtCeilingMultiplierIsExactlyCeiling() {
        assertEquals(1.5, calculator.compute(Tier.T1, 1.5), 1e-12,
                "T1 at multiplier 1.5 must be exactly its ceiling");
    }

    @Test
    void tierOrderingHoldsAtBaseMultiplier() {
        double t1 = calculator.compute(Tier.T1, 1.0);
        double t2 = calculator.compute(Tier.T2, 1.0);
        double t3 = calculator.compute(Tier.T3, 1.0);
        assertTrue(t1 < t2, "T1 base must be below T2 base");
        assertTrue(t2 < t3, "T2 base must be below T3 base");
    }

    @Test
    void negativeMultiplierIsRejected() {
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, -0.1));
    }

    @Test
    void nullMultiplierIsRejected() {
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, null));
    }

    @Test
    void nullTierIsRejected() {
        assertThrows(WeightValidationException.class, () -> calculator.compute(null, 1.0));
    }

    @Test
    void nonFiniteMultiplierIsRejected() {
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, Double.NaN));
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, Double.POSITIVE_INFINITY));
    }

    @Test
    void computationIsDeterministic() {
        double first = calculator.compute(Tier.T2, 1.3);
        double second = calculator.compute(Tier.T2, 1.3);
        assertEquals(first, second, 0.0, "identical inputs must produce bit-identical results");
    }
}
