package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for {@link EffectiveWeightCalculator}.
 *
 * <p>The central claim under test is that no multiplier can push a tier above
 * its ceiling. Each test tries to break that claim rather than merely confirm
 * the happy path.
 */
class EffectiveWeightCalculatorTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void t1NeverExceedsItsCeilingUnderAnyMultiplier() {
        double ceiling = Tier.T1.ceiling();
        double[] multipliers = {0.0d, 0.5d, 1.0d, 1.5d, 2.0d, 10.0d, 1000.0d, Double.MAX_VALUE};
        for (double multiplier : multipliers) {
            double result = calculator.compute(Tier.T1, multiplier);
            assertTrue(result <= ceiling,
                    "T1 exceeded ceiling " + ceiling + " at multiplier " + multiplier + " -> " + result);
        }
    }

    @Test
    void t2NeverExceedsItsCeilingUnderAnyMultiplier() {
        double ceiling = Tier.T2.ceiling();
        double[] multipliers = {0.0d, 1.0d, 2.0d, 10.0d, 1000.0d, Double.MAX_VALUE};
        for (double multiplier : multipliers) {
            double result = calculator.compute(Tier.T2, multiplier);
            assertTrue(result <= ceiling,
                    "T2 exceeded ceiling " + ceiling + " at multiplier " + multiplier + " -> " + result);
        }
    }

    @Test
    void t3NeverExceedsItsCeilingUnderAnyMultiplier() {
        double ceiling = Tier.T3.ceiling();
        double[] multipliers = {0.0d, 1.0d, 2.0d, 10.0d, 1000.0d, Double.MAX_VALUE};
        for (double multiplier : multipliers) {
            double result = calculator.compute(Tier.T3, multiplier);
            assertTrue(result <= ceiling,
                    "T3 exceeded ceiling " + ceiling + " at multiplier " + multiplier + " -> " + result);
        }
    }

    @Test
    void multiplierOfOneReturnsBaseWeight() {
        for (Tier tier : Tier.values()) {
            assertEquals(tier.baseWeight(), calculator.compute(tier, 1.0d), 1e-9);
        }
    }

    @Test
    void multiplierOfZeroReturnsZero() {
        for (Tier tier : Tier.values()) {
            assertEquals(0.0d, calculator.compute(tier, 0.0d), 1e-9);
        }
    }

    @Test
    void negativeMultiplierIsRejected() {
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, -0.1d));
    }

    @Test
    void nullMultiplierIsRejected() {
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, null));
    }

    @Test
    void nullTierIsRejected() {
        assertThrows(WeightValidationException.class, () -> calculator.compute(null, 1.0d));
    }

    @Test
    void nonFiniteMultiplierIsRejected() {
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, Double.NaN));
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, Double.POSITIVE_INFINITY));
    }

    @Test
    void sameInputsProduceBitIdenticalResults() {
        double first = calculator.compute(Tier.T2, 1.7d);
        double second = calculator.compute(Tier.T2, 1.7d);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));
    }
}
