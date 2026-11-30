package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification suite for the effective-weight calculator.
 *
 * <p>The acceptance criterion is that T1 never exceeds 1.5 under any runtime multiplier. These tests try to
 * break that ceiling with extreme multipliers rather than confirming it with a comfortable one
 * (BARCAN-TAG-06, Popper D008).
 */
class EffectiveWeightCalculatorTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void t1NeverExceedsCeilingUnderExtremeMultipliers() {
        Tier t1 = Tier.T1;
        double[] multipliers = {0.0, 0.5, 1.0, 1.5, 2.0, 10.0, 1_000.0, Double.MAX_VALUE};
        for (double multiplier : multipliers) {
            double effective = calculator.compute(t1, multiplier);
            assertTrue(effective <= 1.5,
                    () -> "T1 exceeded 1.5 at multiplier " + multiplier + ": " + effective);
        }
    }

    @Test
    void t1ClampsToCeilingAtHighMultiplier() {
        assertEquals(1.5, calculator.compute(Tier.T1, 100.0), 1e-9);
    }

    @Test
    void t1ScalesBelowCeiling() {
        assertEquals(0.5, calculator.compute(Tier.T1, 0.5), 1e-9);
    }

    @Test
    void negativeMultiplierIsRejected() {
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, -1.0));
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
        double first = calculator.compute(Tier.T1, 1.25);
        double second = calculator.compute(Tier.T1, 1.25);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));
    }
}
