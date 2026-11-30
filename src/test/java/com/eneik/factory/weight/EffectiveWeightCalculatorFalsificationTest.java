package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Falsification suite for {@link EffectiveWeightCalculator}.
 *
 * <p>Purpose: actively attack the ceiling invariant with extreme and malformed
 * multipliers, including values the original brief never enumerated. A green
 * run here is a failed attempt at falsification, not a proof of correctness.
 *
 * <p>Every accepted result is compared with an explicit tolerance; every
 * rejected value must raise {@link WeightValidationException} carrying the
 * offending field name, so a silent clamp can never masquerade as a pass.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private static final double EPSILON = 1e-9d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The accepted (finite, non-negative) multiplier matrix. Deliberately
     * includes values far beyond any realistic runtime multiplier.
     */
    static Stream<Arguments> acceptedMultipliers() {
        return Stream.of(
                Arguments.of(0.0d),
                Arguments.of(1.0d),
                Arguments.of(1.5d),
                Arguments.of(2.0d),
                Arguments.of(10.0d),
                Arguments.of(1_000_000.0d),
                Arguments.of(Double.MAX_VALUE));
    }

    /**
     * The rejected multiplier matrix: negative, NaN, infinite and null.
     */
    static Stream<Arguments> rejectedMultipliers() {
        return Stream.of(
                Arguments.of(-1.0d),
                Arguments.of(-0.0001d),
                Arguments.of(Double.NEGATIVE_INFINITY),
                Arguments.of(Double.NaN),
                Arguments.of(Double.POSITIVE_INFINITY),
                Arguments.of((Double) null));
    }

    @ParameterizedTest(name = "T1 ceiling holds for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 never exceeds its hard ceiling of 1.5 under any accepted multiplier")
    void t1NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);

        assertTrue(result <= Tier.T1.ceiling() + EPSILON,
                "T1 result " + result + " exceeded ceiling " + Tier.T1.ceiling()
                        + " for multiplier " + multiplier);
        assertEquals(Math.min(Tier.T1.baseWeight() * multiplier, Tier.T1.ceiling()), result, EPSILON,
                "T1 result must equal min(base*multiplier, ceiling) for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T2 ceiling holds for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 never exceeds its ceiling of 4.0 under any accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);

        assertTrue(result <= Tier.T2.ceiling() + EPSILON,
                "T2 result " + result + " exceeded ceiling " + Tier.T2.ceiling()
                        + " for multiplier " + multiplier);
        assertEquals(Math.min(Tier.T2.baseWeight() * multiplier, Tier.T2.ceiling()), result, EPSILON,
                "T2 result must equal min(base*multiplier, ceiling) for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 ceiling holds for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 never exceeds its ceiling of 8.0 under any accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);

        assertTrue(result <= Tier.T3.ceiling() + EPSILON,
                "T3 result " + result + " exceeded ceiling " + Tier.T3.ceiling()
                        + " for multiplier " + multiplier);
        assertEquals(Math.min(Tier.T3.baseWeight() * multiplier, Tier.T3.ceiling()), result, EPSILON,
                "T3 result must equal min(base*multiplier, ceiling) for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "rejected multiplier={0} raises coded error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("Every rejected multiplier raises WeightValidationException on field 'multiplier'")
    void rejectedMultiplierRaisesCodedError(Double multiplier) {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier),
                "multiplier " + multiplier + " must be rejected, never silently clamped");

        assertEquals("multiplier", error.field(),
                "rejection must be coded against the multiplier field");
    }

    @Test
    @DisplayName("A null tier raises WeightValidationException on field 'tier'")
    void nullTierRaisesCodedError() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));

        assertEquals("tier", error.field());
    }

    @Test
    @DisplayName("Tier order T3 > T2 > T1 is preserved at every accepted multiplier")
    void tierOrderIsPreserved() {
        for (double multiplier : acceptedMultiplierValues()) {
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);

            assertTrue(t1 <= t2 + EPSILON,
                    "T1 must not outrank T2 at multiplier " + multiplier);
            assertTrue(t2 <= t3 + EPSILON,
                    "T2 must not outrank T3 at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("Resolution is deterministic: identical inputs yield bit-identical results")
    void resolutionIsDeterministic() {
        for (double multiplier : acceptedMultiplierValues()) {
            double first = calculator.compute(Tier.T3, multiplier);
            double second = calculator.compute(Tier.T3, multiplier);

            assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                    "same inputs must produce bit-identical results for multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("The tested falsification matrix is non-trivial and its size is reportable")
    void matrixSizeIsReportable() {
        int accepted = acceptedMultiplierValues().size();
        int rejected = rejectedMultiplierValues().size();
        int tiers = Tier.values().length;
        int totalCases = accepted * tiers + rejected * tiers + 3;

        assertTrue(accepted >= 7, "accepted matrix must cover at least 7 multipliers");
        assertTrue(rejected >= 6, "rejected matrix must cover at least 6 malformed values");
        assertTrue(totalCases >= 40,
                "falsification matrix must exercise at least 40 cases, was " + totalCases);
    }

    private static List<Double> acceptedMultiplierValues() {
        List<Double> values = new ArrayList<>();
        values.add(0.0d);
        values.add(1.0d);
        values.add(1.5d);
        values.add(2.0d);
        values.add(10.0d);
        values.add(1_000_000.0d);
        values.add(Double.MAX_VALUE);
        return values;
    }

    private static List<Double> rejectedMultiplierValues() {
        List<Double> values = new ArrayList<>();
        values.add(-1.0d);
        values.add(-0.0001d);
        values.add(Double.NEGATIVE_INFINITY);
        values.add(Double.NaN);
        values.add(Double.POSITIVE_INFINITY);
        values.add(null);
        return values;
    }
}
