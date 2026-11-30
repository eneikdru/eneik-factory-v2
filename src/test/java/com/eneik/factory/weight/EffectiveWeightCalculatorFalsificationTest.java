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
 * <p>The brief only says "any runtime_multiplier". This suite therefore attacks the
 * resolver with extreme and malformed multipliers instead of re-asserting the happy
 * path: the T1 hard ceiling of 1.5 must hold for every accepted input, and every
 * rejected input must surface the coded {@link WeightValidationException} rather than
 * being silently clamped.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private static final double EPSILON = 1e-9d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /** The multiplier matrix from the acceptance criteria, plus +Infinity. */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d, Double.MAX_VALUE);
    }

    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0d, -0.0001d, -1_000_000.0d, Double.NaN,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY);
    }

    @ParameterizedTest(name = "T1 with multiplier {0} never exceeds 1.5")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 hard ceiling holds for every accepted multiplier")
    void t1NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);

        assertTrue(result <= Tier.T1.ceiling() + EPSILON,
                "T1 effective weight " + result + " exceeded ceiling 1.5 for multiplier " + multiplier);
        assertTrue(result >= 0.0d, "T1 effective weight must never be negative");
    }

    @ParameterizedTest(name = "T2 with multiplier {0} never exceeds 4.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 ceiling holds for every accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);

        assertTrue(result <= Tier.T2.ceiling() + EPSILON,
                "T2 effective weight " + result + " exceeded ceiling 4.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 with multiplier {0} never exceeds 8.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 ceiling holds for every accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);

        assertTrue(result <= Tier.T3.ceiling() + EPSILON,
                "T3 effective weight " + result + " exceeded ceiling 8.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "rejected multiplier {0} raises a coded validation error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("Malformed multipliers are rejected, never clamped")
    void malformedMultipliersAreRejected(double multiplier) {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier));

        assertEquals("multiplier", error.field(),
                "the coded error must name the offending field");
    }

    @Test
    @DisplayName("A null multiplier is rejected with a coded validation error")
    void nullMultiplierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, null));

        assertEquals("multiplier", error.field());
    }

    @Test
    @DisplayName("A null tier is rejected with a coded validation error")
    void nullTierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));

        assertEquals("tier", error.field());
    }

    @ParameterizedTest(name = "multiplier {0} clamps T1 to exactly 1.5")
    @ValueSource(doubles = {1.5d, 2.0d, 10.0d, 1_000_000.0d})
    @DisplayName("Saturating multipliers land exactly on the T1 ceiling")
    void t1SaturatesAtCeiling(double multiplier) {
        assertEquals(Tier.T1.ceiling(), calculator.compute(Tier.T1, multiplier), EPSILON);
    }

    @Test
    @DisplayName("Zero multiplier yields zero, not the base weight")
    void zeroMultiplierYieldsZero() {
        assertEquals(0.0d, calculator.compute(Tier.T1, 0.0d), EPSILON);
        assertEquals(0.0d, calculator.compute(Tier.T2, 0.0d), EPSILON);
        assertEquals(0.0d, calculator.compute(Tier.T3, 0.0d), EPSILON);
    }

    @Test
    @DisplayName("Tier order T3 >> T2 >> T1 holds at the same multiplier")
    void tierOrderHoldsAtSameMultiplier() {
        double multiplier = 1.0d;
        double t1 = calculator.compute(Tier.T1, multiplier);
        double t2 = calculator.compute(Tier.T2, multiplier);
        double t3 = calculator.compute(Tier.T3, multiplier);

        assertTrue(t3 > t2, "T3 (" + t3 + ") must outrank T2 (" + t2 + ")");
        assertTrue(t2 > t1, "T2 (" + t2 + ") must outrank T1 (" + t1 + ")");
    }

    @Test
    @DisplayName("Tier order survives saturation: T3 ceiling > T2 ceiling > T1 ceiling")
    void tierOrderHoldsUnderSaturation() {
        double t1 = calculator.compute(Tier.T1, 1_000_000.0d);
        double t2 = calculator.compute(Tier.T2, 1_000_000.0d);
        double t3 = calculator.compute(Tier.T3, 1_000_000.0d);

        assertTrue(t3 > t2, "saturated T3 (" + t3 + ") must outrank saturated T2 (" + t2 + ")");
        assertTrue(t2 > t1, "saturated T2 (" + t2 + ") must outrank saturated T1 (" + t1 + ")");
    }

    @Test
    @DisplayName("The same inputs always produce a bit-identical result")
    void computationIsDeterministic() {
        double first = calculator.compute(Tier.T2, 1.3d);
        double second = calculator.compute(Tier.T2, 1.3d);

        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));
    }
}
