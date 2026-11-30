package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Falsification suite for {@link EffectiveWeightCalculator}.
 *
 * <p>Purpose: actively attempt to break the T1 hard ceiling (1.5), the T2
 * ceiling (4.0) and the T3 ceiling (8.0) with multipliers the original brief
 * never enumerated. A green run here is a failed attempt at falsification, not
 * a proof of correctness.
 */
class EffectiveWeightFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /** Accepted (finite, non-negative) multipliers, including extremes. */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d, Double.MAX_VALUE);
    }

    /** Rejected multipliers: negative, NaN, null. */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-0.0001d, -1.0d, -1_000_000.0d, Double.NaN, null);
    }

    @ParameterizedTest(name = "T1 with multiplier {0} never exceeds 1.5")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 hard ceiling holds for every accepted multiplier")
    void t1NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);
        assertTrue(result <= 1.5d, "T1 exceeded its 1.5 ceiling: " + result);
        assertTrue(result >= 0.0d, "T1 produced a negative weight: " + result);
    }

    @ParameterizedTest(name = "T2 with multiplier {0} never exceeds 4.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 ceiling holds for every accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);
        assertTrue(result <= 4.0d, "T2 exceeded its 4.0 ceiling: " + result);
        assertTrue(result >= 0.0d, "T2 produced a negative weight: " + result);
    }

    @ParameterizedTest(name = "T3 with multiplier {0} never exceeds 8.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 ceiling holds for every accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);
        assertTrue(result <= 8.0d, "T3 exceeded its 8.0 ceiling: " + result);
        assertTrue(result >= 0.0d, "T3 produced a negative weight: " + result);
    }

    @ParameterizedTest(name = "rejected multiplier {0} raises a typed error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("Negative, NaN and null multipliers raise WeightValidationException")
    void rejectedMultipliersRaiseTypedError(Double multiplier) {
        for (Tier tier : Tier.values()) {
            WeightValidationException ex = assertThrows(
                    WeightValidationException.class,
                    () -> calculator.compute(tier, multiplier),
                    "Expected typed validation error for tier " + tier + " and multiplier " + multiplier);
            assertEquals("multiplier", ex.field(), "Validation error must name the multiplier field");
        }
    }

    @Test
    @DisplayName("Infinite multipliers are rejected, not clamped")
    void infiniteMultipliersAreRejected() {
        assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, Double.POSITIVE_INFINITY));
        assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T3, Double.NEGATIVE_INFINITY));
    }

    @Test
    @DisplayName("Null tier raises a typed error naming the tier field")
    void nullTierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", ex.field());
    }

    @Test
    @DisplayName("Zero multiplier yields exactly zero for every tier")
    void zeroMultiplierYieldsZero() {
        for (Tier tier : Tier.values()) {
            assertEquals(0.0d, calculator.compute(tier, 0.0d), 0.0d,
                    "Zero multiplier must yield zero for " + tier);
        }
    }

    @Test
    @DisplayName("Tier order T3 > T2 > T1 holds at multiplier 1.0")
    void tierOrderHoldsAtUnitMultiplier() {
        double t1 = calculator.compute(Tier.T1, 1.0d);
        double t2 = calculator.compute(Tier.T2, 1.0d);
        double t3 = calculator.compute(Tier.T3, 1.0d);
        assertTrue(t3 > t2, "T3 must outrank T2 at unit multiplier");
        assertTrue(t2 > t1, "T2 must outrank T1 at unit multiplier");
    }

    @Test
    @DisplayName("Tier order survives saturation: T3 ceiling > T2 ceiling > T1 ceiling")
    void tierOrderHoldsAtSaturation() {
        double t1 = calculator.compute(Tier.T1, 1_000_000.0d);
        double t2 = calculator.compute(Tier.T2, 1_000_000.0d);
        double t3 = calculator.compute(Tier.T3, 1_000_000.0d);
        assertEquals(1.5d, t1, 0.0d);
        assertEquals(4.0d, t2, 0.0d);
        assertEquals(8.0d, t3, 0.0d);
        assertTrue(t3 > t2 && t2 > t1, "Saturated ceilings must preserve tier order");
    }

    @Test
    @DisplayName("Computation is deterministic: identical inputs give bit-identical results")
    void computationIsDeterministic() {
        for (Tier tier : Tier.values()) {
            double first = calculator.compute(tier, 1.5d);
            double second = calculator.compute(tier, 1.5d);
            assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                    "Non-deterministic result for " + tier);
        }
    }

    @ParameterizedTest(name = "base weight {0} is below its ceiling")
    @ValueSource(doubles = {1.0d, 2.5d, 5.0d})
    @DisplayName("Every tier base weight is at or below its own ceiling")
    void baseWeightIsWithinCeiling(double baseWeight) {
        for (Tier tier : Tier.values()) {
            if (Double.compare(tier.baseWeight(), baseWeight) == 0) {
                assertTrue(tier.baseWeight() <= tier.ceiling(),
                        "Base weight exceeds ceiling for " + tier);
            }
        }
    }
}
