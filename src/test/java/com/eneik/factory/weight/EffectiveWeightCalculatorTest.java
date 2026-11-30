package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EffectiveWeightCalculatorTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void t3WithMultiplierTenIsCappedAtEight() throws Exception {
        assertEquals(8.0d, calculator.compute(Tier.T3, 10.0d), 0.0d);
    }

    @Test
    void t3BelowCeilingIsNotClamped() throws Exception {
        assertEquals(5.0d, calculator.compute(Tier.T3, 1.0d), 0.0d);
    }

    @Test
    void t2IsCappedAtFour() throws Exception {
        assertEquals(4.0d, calculator.compute(Tier.T2, 100.0d), 0.0d);
    }

    @Test
    void t1NeverExceedsHardCeilingForAnyMultiplier() throws Exception {
        double[] multipliers = {1.0d, 1.5d, 2.0d, 1_000.0d, 1.0e9d, Double.MAX_VALUE};
        for (double multiplier : multipliers) {
            double result = calculator.compute(Tier.T1, multiplier);
            assertTrue(result <= 1.5d,
                    "T1 effective weight exceeded 1.5 for multiplier " + multiplier
                            + " but was " + result);
        }
        assertEquals(1.5d, calculator.compute(Tier.T1, 1.0e9d), 0.0d);
    }

    @Test
    void missingMultiplierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T3, null));
        assertEquals(WeightValidationException.Reason.MISSING_MULTIPLIER, error.reason());
    }

    @Test
    void negativeMultiplierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T2, -1.0d));
        assertEquals(WeightValidationException.Reason.NON_POSITIVE_MULTIPLIER, error.reason());
    }

    @Test
    void zeroMultiplierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, 0.0d));
        assertEquals(WeightValidationException.Reason.NON_POSITIVE_MULTIPLIER, error.reason());
    }

    @Test
    void nonFiniteMultiplierIsRejected() {
        WeightValidationException nan = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T3, Double.NaN));
        assertEquals(WeightValidationException.Reason.NON_FINITE_MULTIPLIER, nan.reason());

        WeightValidationException infinite = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T3, Double.POSITIVE_INFINITY));
        assertEquals(WeightValidationException.Reason.NON_FINITE_MULTIPLIER, infinite.reason());
    }

    @Test
    void missingTierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals(WeightValidationException.Reason.MISSING_TIER, error.reason());
    }

    @Test
    void repeatedComputationIsBitIdentical() throws Exception {
        for (Tier tier : Tier.values()) {
            double first = calculator.compute(tier, 3.7d);
            double second = calculator.compute(tier, 3.7d);
            assertEquals(Double.doubleToRawLongBits(first), Double.doubleToRawLongBits(second),
                    "non-deterministic result for tier " + tier.name());
        }
    }

    @Test
    void tierCeilingsAreRigidlyFixed() {
        assertEquals(1.5d, Tier.T1.ceiling(), 0.0d);
        assertEquals(4.0d, Tier.T2.ceiling(), 0.0d);
        assertEquals(8.0d, Tier.T3.ceiling(), 0.0d);
        assertEquals(1.0d, Tier.T1.baseWeight(), 0.0d);
        assertEquals(2.5d, Tier.T2.baseWeight(), 0.0d);
        assertEquals(5.0d, Tier.T3.baseWeight(), 0.0d);
    }
}
