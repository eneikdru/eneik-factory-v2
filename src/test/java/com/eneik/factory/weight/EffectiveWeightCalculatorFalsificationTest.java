package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Falsification suite for {@link EffectiveWeightCalculator}.
 *
 * <p>Purpose: actively try to break the tier ceiling with multipliers the original
 * brief never enumerated (0, 1, 1.5, 2, 10, 1e6, negative, NaN, null, infinities).
 * A green run here is a failed attempt at falsification, not a proof of correctness.
 *
 * <p>Every accepted result is asserted to be at most the tier ceiling; every rejected
 * value is asserted to raise the coded {@link WeightValidationException} with the
 * expected offending field, so a silent clamp can never masquerade as validation.
 */
class EffectiveWeightCalculatorFalsificationTest {

    /** T1 hard ceiling from the brief: base 1.0, max 1.5. */
    private static final double T1_CEILING = 1.5d;
    /** T2 ceiling from the brief: base 2.5, max 4.0. */
    private static final double T2_CEILING = 4.0d;
    /** T3 ceiling from the brief: base 5.0, max 8.0. */
    private static final double T3_CEILING = 8.0d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The falsification matrix. Deliberately includes values outside the documented
     * domain so the rejection path is exercised, not just the clamp path.
     */
    static Stream<Arguments> multiplierMatrix() {
        return Stream.of(
                Arguments.of("zero", 0.0d),
                Arguments.of("one", 1.0d),
                Arguments.of("one-and-half", 1.5d),
                Arguments.of("two", 2.0d),
                Arguments.of("ten", 10.0d),
                Arguments.of("one-million", 1_000_000.0d),
                Arguments.of("negative", -1.0d),
                Arguments.of("negative-large", -1_000_000.0d),
                Arguments.of("nan", Double.NaN),
                Arguments.of("positive-infinity", Double.POSITIVE_INFINITY),
                Arguments.of("negative-infinity", Double.NEGATIVE_INFINITY),
                Arguments.of("null", null));
    }

    /**
     * Number of matrix rows, asserted so the CI report can state the tested matrix size
     * and so a silently shrunk matrix fails the build.
     */
    @Test
    @DisplayName("falsification matrix has the expected size")
    void matrixSizeIsStable() {
        long size = multiplierMatrix().count();
        assertEquals(12L, size, "falsification matrix must contain 12 multiplier rows");
    }

    @ParameterizedTest(name = "T1 ceiling holds for multiplier [{0}]")
    @MethodSource("multiplierMatrix")
    @DisplayName("T1 never exceeds its hard ceiling of 1.5 under any multiplier")
    void t1NeverExceedsCeiling(String label, Double multiplier) {
        assertCeilingHolds(Tier.T1, multiplier, T1_CEILING);
    }

    @ParameterizedTest(name = "T2 ceiling holds for multiplier [{0}]")
    @MethodSource("multiplierMatrix")
    @DisplayName("T2 never exceeds its ceiling of 4.0 under any multiplier")
    void t2NeverExceedsCeiling(String label, Double multiplier) {
        assertCeilingHolds(Tier.T2, multiplier, T2_CEILING);
    }

    @ParameterizedTest(name = "T3 ceiling holds for multiplier [{0}]")
    @MethodSource("multiplierMatrix")
    @DisplayName("T3 never exceeds its ceiling of 8.0 under any multiplier")
    void t3NeverExceedsCeiling(String label, Double multiplier) {
        assertCeilingHolds(Tier.T3, multiplier, T3_CEILING);
    }

    /**
     * Shared assertion: either the value is rejected with the coded validation error on
     * the multiplier field, or the accepted value is finite and at most the ceiling.
     */
    private void assertCeilingHolds(Tier tier, Double multiplier, double ceiling) {
        if (multiplier == null || multiplier.isNaN() || multiplier.isInfinite() || multiplier < 0.0d) {
            WeightValidationException ex = assertThrows(
                    WeightValidationException.class,
                    () -> calculator.compute(tier, multiplier),
                    "malformed multiplier must be rejected, not silently clamped");
            assertEquals("multiplier", ex.field(), "rejection must name the multiplier field");
            return;
        }

        double effective = calculator.compute(tier, multiplier);
        assertTrue(Double.isFinite(effective), "accepted weight must be finite");
        assertTrue(
                effective <= ceiling,
                () -> "effective weight " + effective + " exceeded ceiling " + ceiling
                        + " for tier " + tier + " and multiplier " + multiplier);
        assertTrue(effective >= 0.0d, "accepted weight must never be negative");
    }

    @ParameterizedTest(name = "null tier is rejected")
    @ValueSource(doubles = {0.0d, 1.0d, 1e6})
    @DisplayName("a null tier is a coded validation error, not a NullPointerException")
    void nullTierIsRejected(double multiplier) {
        WeightValidationException ex = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(null, multiplier));
        assertEquals("tier", ex.field());
    }

    @Test
    @DisplayName("T1 saturates exactly at 1.5 for a huge multiplier")
    void t1SaturatesAtCeiling() {
        assertEquals(T1_CEILING, calculator.compute(Tier.T1, 1_000_000.0d), 0.0d);
    }

    @Test
    @DisplayName("tier order T3 > T2 > T1 is preserved at every accepted multiplier")
    void tierOrderIsPreserved() {
        double[] accepted = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d};
        for (double multiplier : accepted) {
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);
            assertTrue(t3 >= t2, "T3 must not rank below T2 at multiplier " + multiplier);
            assertTrue(t2 >= t1, "T2 must not rank below T1 at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("resolution is deterministic: identical inputs give bit-identical results")
    void resolutionIsDeterministic() {
        for (double multiplier : new double[] {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d}) {
            double first = calculator.compute(Tier.T1, multiplier);
            double second = calculator.compute(Tier.T1, multiplier);
            assertEquals(
                    Double.doubleToLongBits(first),
                    Double.doubleToLongBits(second),
                    "same inputs must produce bit-identical output");
        }
    }
}
