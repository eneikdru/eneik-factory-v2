package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the single effective-weight calculator.
 *
 * <p>The central claim under test is "T1 never exceeds 1.5 under any runtime
 * multiplier". A test that only checks one multiplier cannot falsify that
 * claim, so this test sweeps a wide range of multipliers, including values far
 * beyond the ceiling and the exact boundary, and asserts the clamp holds every
 * time.</p>
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void t1NeverExceedsItsHardCeilingUnderAnyMultiplier() {
        double[] multipliers = {
                0.0d, 0.1d, 0.5d, 1.0d, 1.4d, 1.5d, 1.5000001d, 2.0d, 3.0d,
                10.0d, 100.0d, 1_000.0d, 1_000_000.0d, Double.MAX_VALUE
        };
        for (double multiplier : multipliers) {
            double effective = calculator.compute(Tier.T1, multiplier);
            assertTrue(effective <= 1.5d,
                    "T1 exceeded 1.5 at multiplier=" + multiplier + " -> " + effective);
        }
    }

    @Test
    void t1SaturatesAtCeilingRatherThanGrowing() {
        assertEquals(1.5d, calculator.compute(Tier.T1, 100.0d), 0.0d);
        assertEquals(1.5d, calculator.compute(Tier.T1, Double.MAX_VALUE), 0.0d);
    }

    @Test
    void t2AndT3AlsoRespectTheirCeilings() {
        assertEquals(4.0d, calculator.compute(Tier.T2, 1_000.0d), 0.0d);
        assertEquals(8.0d, calculator.compute(Tier.T3, 1_000.0d), 0.0d);
        assertTrue(calculator.compute(Tier.T3, 1.0d) > calculator.compute(Tier.T2, 1.0d),
                "T3 must outrank T2 at the same multiplier");
        assertTrue(calculator.compute(Tier.T2, 1.0d) > calculator.compute(Tier.T1, 1.0d),
                "T2 must outrank T1 at the same multiplier");
    }

    @Test
    void negativeMultiplierIsRejectedNotClamped() {
        assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, -1.0d));
    }

    @Test
    void nonFiniteMultiplierIsRejected() {
        assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, Double.NaN));
        assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, Double.POSITIVE_INFINITY));
    }

    @Test
    void nullInputsAreRejected() {
        assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, null));
    }

    @Test
    void sameInputsProduceBitIdenticalResults() {
        double first = calculator.compute(Tier.T2, 0.37d);
        double second = calculator.compute(Tier.T2, 0.37d);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));
    }
}
