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
 * <p>This suite does not try to confirm that the calculator works. It tries to
 * break it: every tier is attacked with a matrix of multipliers the original
 * brief never enumerated (zero, fractional, huge, negative, NaN, null). The
 * only acceptable outcomes are (a) a result at or below the tier ceiling, or
 * (b) a typed {@link WeightValidationException} naming the offending field.
 *
 * <p>The matrix is built once and its size is asserted, so a silently shrunk
 * matrix cannot masquerade as a green run.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private static final double T1_CEILING = 1.5d;
    private static final double T2_CEILING = 4.0d;
    private static final double T3_CEILING = 8.0d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The full falsification matrix. {@code null} is included deliberately: it
     * is a legal element of a {@code Double[]} and must be rejected, not
     * silently treated as zero or one.
     */
    static Stream<Arguments> multiplierMatrix() {
        List<Arguments> matrix = new ArrayList<>();
        Double[] values = new Double[] {
            0.0d,
            1.0d,
            1.5d,
            2.0d,
            10.0d,
            1_000_000.0d,
            -1.0d,
            -0.5d,
            Double.NaN,
            Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY,
            null
        };
        for (Tier tier : Tier.values()) {
            for (Double value : values) {
                matrix.add(Arguments.of(tier, value));
            }
        }
        return matrix.stream();
    }

    @Test
    @DisplayName("the falsification matrix is not silently empty or shrunk")
    void matrixHasExpectedSize() {
        long size = multiplierMatrix().count();
        assertEquals(Tier.values().length * 12L, size,
                "matrix must cover every tier against every multiplier value");
        assertTrue(size >= 36L, "matrix must contain at least 36 cases");
    }

    @ParameterizedTest(name = "{0} with multiplier {1}")
    @MethodSource("multiplierMatrix")
    @DisplayName("every accepted result respects the tier ceiling; every rejected value is a typed error")
    void ceilingHoldsOrInputIsRejected(Tier tier, Double multiplier) {
        if (isRejected(multiplier)) {
            WeightValidationException error = assertThrows(
                    WeightValidationException.class,
                    () -> calculator.compute(tier, multiplier),
                    "invalid multiplier must be rejected, never clamped");
            assertEquals("multiplier", error.field(),
                    "rejection must name the multiplier field");
            return;
        }

        double result = calculator.compute(tier, multiplier);
        assertTrue(result <= tier.ceiling(),
                "effective weight " + result + " exceeded ceiling " + tier.ceiling()
                        + " for " + tier + " with multiplier " + multiplier);
        assertTrue(result >= 0.0d,
                "effective weight must never be negative for " + tier
                        + " with multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T1 ceiling under multiplier {0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 never exceeds its hard ceiling of 1.5")
    void t1NeverExceedsHardCeiling(Double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);
        assertTrue(result <= T1_CEILING,
                "T1 ceiling breached: " + result + " > " + T1_CEILING
                        + " at multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T2 ceiling under multiplier {0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 never exceeds its ceiling of 4.0")
    void t2NeverExceedsCeiling(Double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);
        assertTrue(result <= T2_CEILING,
                "T2 ceiling breached: " + result + " > " + T2_CEILING
                        + " at multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 ceiling under multiplier {0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 never exceeds its ceiling of 8.0")
    void t3NeverExceedsCeiling(Double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);
        assertTrue(result <= T3_CEILING,
                "T3 ceiling breached: " + result + " > " + T3_CEILING
                        + " at multiplier " + multiplier);
    }

    @Test
    @DisplayName("tier order T3 > T2 > T1 holds at the saturation point")
    void tierOrderHoldsAtSaturation() {
        double t1 = calculator.compute(Tier.T1, 1_000_000.0d);
        double t2 = calculator.compute(Tier.T2, 1_000_000.0d);
        double t3 = calculator.compute(Tier.T3, 1_000_000.0d);
        assertTrue(t3 > t2, "T3 must outrank T2 at saturation: " + t3 + " vs " + t2);
        assertTrue(t2 > t1, "T2 must outrank T1 at saturation: " + t2 + " vs " + t1);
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
    @DisplayName("the same inputs always produce a bit-identical result")
    void computationIsDeterministic() {
        double first = calculator.compute(Tier.T2, 1.5d);
        double second = calculator.compute(Tier.T2, 1.5d);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                "repeated computation must be bit-identical");
    }

    static Stream<Arguments> acceptedMultipliers() {
        return Stream.of(
                Arguments.of(0.0d),
                Arguments.of(1.0d),
                Arguments.of(1.5d),
                Arguments.of(2.0d),
                Arguments.of(10.0d),
                Arguments.of(1_000_000.0d));
    }

    private static boolean isRejected(Double multiplier) {
        return multiplier == null
                || multiplier.isNaN()
                || multiplier.isInfinite()
                || multiplier < 0.0d;
    }
}
