package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Falsification tests for the effective-weight ceiling invariant.
 *
 * <p>These tests try to break the ceiling rather than confirm it: they sweep
 * multipliers from zero to extreme values and assert that no tier can ever
 * exceed its declared ceiling. A regression that removes the clamp in
 * {@link EffectiveWeightCalculator} flips these assertions.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @ParameterizedTest
    @ValueSource(doubles = {0.0d, 0.5d, 1.0d, 1.5d, 2.0d, 3.0d, 10.0d, 1000.0d, 1.0e9d})
    @DisplayName("T1 never exceeds its hard ceiling of 1.5 under any multiplier")
    void t1NeverExceedsCeiling(double multiplier) {
        double effective = calculator.compute(Tier.T1, multiplier);
        assertTrue(
            effective <= Tier.T1.ceiling(),
            "T1 effective weight " + effective + " exceeded ceiling " + Tier.T1.ceiling()
        );
    }

    @ParameterizedTest
    @ValueSource(doubles = {0.0d, 1.0d, 2.0d, 10.0d, 1.0e9d})
    @DisplayName("T2 never exceeds its ceiling of 4.0")
    void t2NeverExceedsCeiling(double multiplier) {
        double effective = calculator.compute(Tier.T2, multiplier);
        assertTrue(effective <= Tier.T2.ceiling());
    }

    @ParameterizedTest
    @ValueSource(doubles = {0.0d, 1.0d, 2.0d, 10.0d, 1.0e9d})
    @DisplayName("T3 never exceeds its ceiling of 8.0")
    void t3NeverExceedsCeiling(double multiplier) {
        double effective = calculator.compute(Tier.T3, multiplier);
        assertTrue(effective <= Tier.T3.ceiling());
    }

    @Test
    @DisplayName("T1 at multiplier 1.0 equals its base weight of 1.0")
    void t1AtUnitMultiplierEqualsBase() {
        assertEquals(1.0d, calculator.compute(Tier.T1, 1.0d), 1.0e-9d);
    }

    @Test
    @DisplayName("T1 at multiplier 2.0 is clamped to 1.5, not 2.0")
    void t1AtDoubleMultiplierIsClamped() {
        assertEquals(1.5d, calculator.compute(Tier.T1, 2.0d), 1.0e-9d);
    }

    @Test
    @DisplayName("T3 at multiplier 1.0 equals its base weight of 5.0")
    void t3AtUnitMultiplierEqualsBase() {
        assertEquals(5.0d, calculator.compute(Tier.T3, 1.0d), 1.0e-9d);
    }

    @Test
    @DisplayName("T3 at multiplier 2.0 is clamped to 8.0, not 10.0")
    void t3AtDoubleMultiplierIsClamped() {
        assertEquals(8.0d, calculator.compute(Tier.T3, 2.0d), 1.0e-9d);
    }

    @Test
    @DisplayName("Tier ordering holds: T3 base > T2 base > T1 base")
    void tierOrderingHolds() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
    }

    @Test
    @DisplayName("A negative multiplier is rejected")
    void negativeMultiplierIsRejected() {
        assertThrows(
            WeightValidationException.class,
            () -> calculator.compute(Tier.T1, -1.0d)
        );
    }

    @Test
    @DisplayName("A null multiplier is rejected")
    void nullMultiplierIsRejected() {
        assertThrows(
            WeightValidationException.class,
            () -> calculator.compute(Tier.T1, null)
        );
    }

    @Test
    @DisplayName("A null tier is rejected")
    void nullTierIsRejected() {
        assertThrows(
            WeightValidationException.class,
            () -> calculator.compute(null, 1.0d)
        );
    }

    @Test
    @DisplayName("A NaN multiplier is rejected")
    void nanMultiplierIsRejected() {
        assertThrows(
            WeightValidationException.class,
            () -> calculator.compute(Tier.T1, Double.NaN)
        );
    }

    @Test
    @DisplayName("An infinite multiplier is rejected")
    void infiniteMultiplierIsRejected() {
        assertThrows(
            WeightValidationException.class,
            () -> calculator.compute(Tier.T1, Double.POSITIVE_INFINITY)
        );
    }
}
