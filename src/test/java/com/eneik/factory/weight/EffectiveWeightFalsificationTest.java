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
 * <p>The goal is not to confirm the calculator works, but to actively search for
 * an input that breaks the tier ceiling. The multiplier matrix deliberately
 * contains values the original brief never enumerated: zero, the exact ceiling
 * ratio, large finite values, a million, negative, NaN, null and infinity.</p>
 *
 * <p>Every accepted result must be at most the tier ceiling; every rejected
 * value must raise {@link WeightValidationException} naming the offending
 * field. No assertion here tolerates a silent clamp of invalid input.</p>
 */
class EffectiveWeightFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The falsification matrix. Each entry is (label, multiplier).
     *
     * <p>Accepted values: 0, 1, 1.5, 2, 10, 1e6.
     * Rejected values: -1, -0.0001, NaN, null, +Infinity, -Infinity.</p>
     */
    static Stream<Arguments> multiplierMatrix() {
        List<Arguments> matrix = new ArrayList<>();
        matrix.add(Arguments.of("zero", 0.0d));
        matrix.add(Arguments.of("one", 1.0d));
        matrix.add(Arguments.of("one-and-a-half", 1.5d));
        matrix.add(Arguments.of("two", 2.0d));
        matrix.add(Arguments.of("ten", 10.0d));
        matrix.add(Arguments.of("one-million", 1_000_000.0d));
        matrix.add(Arguments.of("negative", -1.0d));
        matrix.add(Arguments.of("negative-tiny", -0.0001d));
        matrix.add(Arguments.of("nan", Double.NaN));
        matrix.add(Arguments.of("null", null));
        matrix.add(Arguments.of("positive-infinity", Double.POSITIVE_INFINITY));
        matrix.add(Arguments.of("negative-infinity", Double.NEGATIVE_INFINITY));
        return matrix.stream();
    }

    /**
     * The size of the tested matrix, asserted so the report cannot silently
     * shrink the matrix without failing the build.
     */
    @Test
    @DisplayName("falsification matrix covers 12 multipliers across 3 tiers (36 cases)")
    void matrixSizeIsFixed() {
        long multipliers = multiplierMatrix().count();
        assertEquals(12L, multipliers, "multiplier matrix size changed");
        assertEquals(36L, multipliers * Tier.values().length,
                "total falsification cases changed");
    }

    @ParameterizedTest(name = "T1 ceiling holds for multiplier={0}")
    @MethodSource("multiplierMatrix")
    @DisplayName("T1 never exceeds 1.5 under any multiplier")
    void t1NeverExceedsCeiling(String label, Double multiplier) {
        assertCeilingHolds(Tier.T1, multiplier);
    }

    @ParameterizedTest(name = "T2 ceiling holds for multiplier={0}")
    @MethodSource("multiplierMatrix")
    @DisplayName("T2 never exceeds 4.0 under any multiplier")
    void t2NeverExceedsCeiling(String label, Double multiplier) {
        assertCeilingHolds(Tier.T2, multiplier);
    }

    @ParameterizedTest(name = "T3 ceiling holds for multiplier={0}")
    @MethodSource("multiplierMatrix")
    @DisplayName("T3 never exceeds 8.0 under any multiplier")
    void t3NeverExceedsCeiling(String label, Double multiplier) {
        assertCeilingHolds(Tier.T3, multiplier);
    }

    /**
     * Shared falsification body: either the calculator rejects the input with a
     * typed error, or it returns a finite value at or below the ceiling.
     */
    private void assertCeilingHolds(Tier tier, Double multiplier) {
        if (isRejected(multiplier)) {
            WeightValidationException error = assertThrows(
                    WeightValidationException.class,
                    () -> calculator.compute(tier, multiplier),
                    "expected typed rejection for multiplier=" + multiplier);
            assertEquals("multiplier", error.field(),
                    "rejection must name the multiplier field");
            return;
        }

        double effective = calculator.compute(tier, multiplier);
        assertTrue(Double.isFinite(effective),
                "effective weight must be finite, got " + effective);
        assertTrue(effective <= tier.ceiling(),
                "effective weight " + effective + " exceeded ceiling " + tier.ceiling()
                        + " for tier " + tier + " and multiplier " + multiplier);
        assertTrue(effective >= 0.0d,
                "effective weight must never be negative, got " + effective);
    }

    private static boolean isRejected(Double multiplier) {
        return multiplier == null
                || multiplier.isNaN()
                || multiplier.isInfinite()
                || multiplier < 0.0d;
    }

    @Test
    @DisplayName("a null tier is rejected with a typed error naming the tier field")
    void nullTierIsRejected() {
        WeightValidationException error = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", error.field());
    }

    @Test
    @DisplayName("tier order is preserved: T3 > T2 > T1 at every accepted multiplier")
    void tierOrderIsPreserved() {
        double[] accepted = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d};
        for (double multiplier : accepted) {
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);
            assertTrue(t3 >= t2,
                    "T3 (" + t3 + ") must not rank below T2 (" + t2 + ") at multiplier " + multiplier);
            assertTrue(t2 >= t1,
                    "T2 (" + t2 + ") must not rank below T1 (" + t1 + ") at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("the same inputs always produce a bit-identical result")
    void computationIsDeterministic() {
        for (Tier tier : Tier.values()) {
            double first = calculator.compute(tier, 1.5d);
            double second = calculator.compute(tier, 1.5d);
            assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                    "non-deterministic result for tier " + tier);
        }
    }
}
