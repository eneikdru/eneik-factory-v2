package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the effective-weight ceiling invariant.
 *
 * <p>The acceptance criterion is that T1 never exceeds 1.5 under any runtime
 * multiplier. These tests sweep a wide, deterministic range of multipliers
 * (including extreme and fractional values) and assert the ceiling holds on
 * every one of them. A single counterexample fails the suite.
 */
class EffectiveWeightCeilingFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void t1NeverExceedsItsCeilingUnderAnyMultiplier() {
        double[] multipliers = {
                0.0d, 0.1d, 0.25d, 0.5d, 0.75d, 1.0d, 1.5d, 2.0d, 3.0d,
                5.0d, 10.0d, 100.0d, 1_000.0d, 1_000_000.0d, Double.MAX_VALUE
        };

        for (double multiplier : multipliers) {
            double effective = calculator.compute(Tier.T1, multiplier);
            assertTrue(effective <= Tier.T1.ceiling(),
                    "T1 exceeded ceiling at multiplier " + multiplier + ": " + effective);
            assertTrue(effective <= 1.5d,
                    "T1 must never exceed 1.5 at multiplier " + multiplier + ": " + effective);
        }
    }

    @Test
    void t1ClampsToCeilingAtLargeMultiplier() {
        assertEquals(Tier.T1.ceiling(), calculator.compute(Tier.T1, 1_000_000.0d), 1e-12);
    }

    @Test
    void t2AndT3AlsoRespectTheirCeilings() {
        double[] multipliers = {0.0d, 1.0d, 2.0d, 10.0d, 1_000_000.0d};
        for (double multiplier : multipliers) {
            assertTrue(calculator.compute(Tier.T2, multiplier) <= Tier.T2.ceiling(),
                    "T2 exceeded ceiling at multiplier " + multiplier);
            assertTrue(calculator.compute(Tier.T3, multiplier) <= Tier.T3.ceiling(),
                    "T3 exceeded ceiling at multiplier " + multiplier);
        }
    }

    @Test
    void tierOrderingHoldsAtSaturation() {
        double t1 = calculator.compute(Tier.T1, 1_000_000.0d);
        double t2 = calculator.compute(Tier.T2, 1_000_000.0d);
        double t3 = calculator.compute(Tier.T3, 1_000_000.0d);
        assertTrue(t1 < t2, "T1 ceiling must stay below T2 ceiling");
        assertTrue(t2 < t3, "T2 ceiling must stay below T3 ceiling");
    }

    @Test
    void negativeMultiplierIsRejected() {
        assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, -0.1d));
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
    void computationIsDeterministic() {
        double first = calculator.compute(Tier.T2, 1.7d);
        double second = calculator.compute(Tier.T2, 1.7d);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                "same inputs must produce a bit-identical result");
    }
}
