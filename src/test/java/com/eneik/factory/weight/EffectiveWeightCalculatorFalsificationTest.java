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
 * Falsification suite for the effective-weight resolver.
 *
 * <p>Popper (BARCAN-TAG-06): the goal is not to confirm the calculator works,
 * but to attack it with inputs the brief never enumerated and try to break the
 * T1 hard ceiling (1.5) and the tier order T3 &gt; T2 &gt; T1. Every accepted
 * result must be at or below the tier ceiling; every rejected value must raise
 * the coded {@link WeightValidationException}.</p>
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /** Accepted multipliers: finite and non-negative. */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d, Double.MAX_VALUE);
    }

    /** Rejected multipliers: negative, NaN, infinite, null. */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0d, -0.0001d, -1_000_000.0d, Double.NaN,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, null);
    }

    @ParameterizedTest(name = "T1 with multiplier {0} never exceeds 1.5")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 hard ceiling holds for every accepted multiplier")
    void t1NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);
        assertTrue(result <= 1.5d,
                "T1 effective weight must never exceed 1.5, got " + result + " for multiplier " + multiplier);
        assertTrue(result >= 0.0d, "T1 effective weight must be non-negative, got " + result);
    }

    @ParameterizedTest(name = "T2 with multiplier {0} never exceeds 4.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 ceiling holds for every accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);
        assertTrue(result <= 4.0d,
                "T2 effective weight must never exceed 4.0, got " + result + " for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 with multiplier {0} never exceeds 8.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 ceiling holds for every accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);
        assertTrue(result <= 8.0d,
                "T3 effective weight must never exceed 8.0, got " + result + " for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "rejected multiplier {0} raises coded validation error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("Malformed multipliers are rejected, never silently clamped")
    void rejectedMultipliersRaiseCodedError(Double multiplier) {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier),
                "multiplier " + multiplier + " must be rejected");
        assertEquals("multiplier", ex.field(),
                "the coded error must name the offending field");
    }

    @Test
    @DisplayName("A null tier is rejected with a coded error")
    void nullTierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", ex.field());
    }

    @Test
    @DisplayName("Multiplier 1.0 yields exactly the tier base weight")
    void unitMultiplierYieldsBaseWeight() {
        assertEquals(1.0d, calculator.compute(Tier.T1, 1.0d), 0.0d);
        assertEquals(2.5d, calculator.compute(Tier.T2, 1.0d), 0.0d);
        assertEquals(5.0d, calculator.compute(Tier.T3, 1.0d), 0.0d);
    }

    @Test
    @DisplayName("Zero multiplier yields zero, not a negative or NaN value")
    void zeroMultiplierYieldsZero() {
        assertEquals(0.0d, calculator.compute(Tier.T1, 0.0d), 0.0d);
        assertEquals(0.0d, calculator.compute(Tier.T3, 0.0d), 0.0d);
    }

    @Test
    @DisplayName("Tier order T3 > T2 > T1 holds at the same multiplier")
    void tierOrderHoldsAtSameMultiplier() {
        double multiplier = 1.0d;
        double t1 = calculator.compute(Tier.T1, multiplier);
        double t2 = calculator.compute(Tier.T2, multiplier);
        double t3 = calculator.compute(Tier.T3, multiplier);
        assertTrue(t3 > t2, "T3 must outrank T2");
        assertTrue(t2 > t1, "T2 must outrank T1");
    }

    @Test
    @DisplayName("Tier order survives saturation: T3 ceiling still outranks T2 ceiling")
    void tierOrderHoldsAtSaturation() {
        double t1 = calculator.compute(Tier.T1, 1_000_000.0d);
        double t2 = calculator.compute(Tier.T2, 1_000_000.0d);
        double t3 = calculator.compute(Tier.T3, 1_000_000.0d);
        assertEquals(1.5d, t1, 0.0d);
        assertEquals(4.0d, t2, 0.0d);
        assertEquals(8.0d, t3, 0.0d);
        assertTrue(t3 > t2 && t2 > t1, "saturated ceilings must preserve tier order");
    }

    @Test
    @DisplayName("The same inputs always produce a bit-identical result")
    void computationIsDeterministic() {
        double first = calculator.compute(Tier.T2, 1.7d);
        double second = calculator.compute(Tier.T2, 1.7d);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));
    }

    @ParameterizedTest
    @ValueSource(doubles = {0.0d, 0.5d, 1.0d, 1.5d, 2.0d, 10.0d, 1e6})
    @DisplayName("Every accepted result is finite and within the tier ceiling")
    void acceptedResultsAreFiniteAndBounded(double multiplier) {
        for (Tier tier : Tier.values()) {
            double result = calculator.compute(tier, multiplier);
            assertTrue(Double.isFinite(result), "result must be finite for " + tier);
            assertTrue(result <= tier.ceiling(),
                    tier + " result " + result + " exceeded ceiling " + tier.ceiling());
        }
    }
}
