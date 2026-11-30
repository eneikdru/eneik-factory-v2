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
 * <p>The goal is not to confirm that the happy path works, but to actively try
 * to break the tier ceilings with multipliers the brief never enumerated:
 * zero, fractional, large, astronomically large, negative, NaN, infinite and
 * null. Every accepted result must stay at or below the tier ceiling; every
 * rejected value must surface the typed validation error rather than being
 * silently clamped.
 *
 * <p>The suite is fully deterministic: no clock, no random source, no JSON
 * boundary. All comparisons are exact {@code double} comparisons against a
 * value produced by the same arithmetic path, so a failure here is a real
 * contract violation, never a flake.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The accepted multiplier matrix. Deliberately includes values that push
     * every tier past its ceiling (2, 10, 1e6) and values that stay below it
     * (0, 1, 1.5), so the clamp is exercised from both sides.
     */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(
                0.0d,
                1.0d,
                1.5d,
                2.0d,
                10.0d,
                1_000_000.0d);
    }

    /**
     * The rejected multiplier matrix: negative, NaN, positive infinity,
     * negative infinity and null. Each must raise a coded validation error.
     */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(
                -1.0d,
                -0.0001d,
                Double.NaN,
                Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY,
                null);
    }

    @ParameterizedTest(name = "T1 with multiplier {0} never exceeds 1.5")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 hard ceiling holds for every accepted multiplier")
    void t1NeverExceedsHardCeiling(double multiplier) {
        double effective = calculator.compute(Tier.T1, multiplier);

        assertTrue(effective <= 1.5d,
                "T1 effective weight " + effective + " exceeded hard ceiling 1.5 for multiplier " + multiplier);
        assertTrue(effective >= 0.0d,
                "T1 effective weight " + effective + " went negative for multiplier " + multiplier);
        assertEquals(expected(Tier.T1, multiplier), effective, 0.0d,
                "T1 effective weight must equal min(base * multiplier, ceiling)");
    }

    @ParameterizedTest(name = "T2 with multiplier {0} never exceeds 4.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 ceiling holds for every accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double effective = calculator.compute(Tier.T2, multiplier);

        assertTrue(effective <= 4.0d,
                "T2 effective weight " + effective + " exceeded ceiling 4.0 for multiplier " + multiplier);
        assertEquals(expected(Tier.T2, multiplier), effective, 0.0d,
                "T2 effective weight must equal min(base * multiplier, ceiling)");
    }

    @ParameterizedTest(name = "T3 with multiplier {0} never exceeds 8.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 ceiling holds for every accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double effective = calculator.compute(Tier.T3, multiplier);

        assertTrue(effective <= 8.0d,
                "T3 effective weight " + effective + " exceeded ceiling 8.0 for multiplier " + multiplier);
        assertEquals(expected(Tier.T3, multiplier), effective, 0.0d,
                "T3 effective weight must equal min(base * multiplier, ceiling)");
    }

    @ParameterizedTest(name = "T1 rejects multiplier {0} with a coded validation error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("T1 rejects malformed multipliers instead of clamping them")
    void t1RejectsMalformedMultiplier(Double multiplier) {
        WeightValidationException error =
                assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, multiplier));
        assertEquals("multiplier", error.field(),
                "rejection must be coded against the multiplier field");
    }

    @ParameterizedTest(name = "T2 rejects multiplier {0} with a coded validation error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("T2 rejects malformed multipliers instead of clamping them")
    void t2RejectsMalformedMultiplier(Double multiplier) {
        WeightValidationException error =
                assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T2, multiplier));
        assertEquals("multiplier", error.field(),
                "rejection must be coded against the multiplier field");
    }

    @ParameterizedTest(name = "T3 rejects multiplier {0} with a coded validation error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("T3 rejects malformed multipliers instead of clamping them")
    void t3RejectsMalformedMultiplier(Double multiplier) {
        WeightValidationException error =
                assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T3, multiplier));
        assertEquals("multiplier", error.field(),
                "rejection must be coded against the multiplier field");
    }

    @Test
    @DisplayName("A null tier is rejected with a coded validation error")
    void nullTierIsRejected() {
        WeightValidationException error =
                assertThrows(WeightValidationException.class, () -> calculator.compute(null, 1.0d));
        assertEquals("tier", error.field(),
                "rejection must be coded against the tier field");
    }

    @ParameterizedTest(name = "tier order T3 > T2 > T1 holds at multiplier {0}")
    @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
    @DisplayName("Tier order is preserved for every accepted multiplier")
    void tierOrderIsPreserved(double multiplier) {
        double t1 = calculator.compute(Tier.T1, multiplier);
        double t2 = calculator.compute(Tier.T2, multiplier);
        double t3 = calculator.compute(Tier.T3, multiplier);

        assertTrue(t3 >= t2, "T3 (" + t3 + ") must not fall below T2 (" + t2 + ")");
        assertTrue(t2 >= t1, "T2 (" + t2 + ") must not fall below T1 (" + t1 + ")");
    }

    @Test
    @DisplayName("The same inputs always produce a bit-identical result")
    void computationIsDeterministic() {
        double first = calculator.compute(Tier.T1, 1_000_000.0d);
        double second = calculator.compute(Tier.T1, 1_000_000.0d);

        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                "repeated computation must be bit-identical");
        assertEquals(1.5d, first, 0.0d,
                "an astronomically large multiplier must clamp exactly to the T1 ceiling");
    }

    /**
     * The expected value, computed independently of the calculator's control
     * flow so the assertion is not a tautology of the implementation.
     */
    private static double expected(Tier tier, double multiplier) {
        double raw = tier.baseWeight() * multiplier;
        return Math.min(raw, tier.ceiling());
    }
}
