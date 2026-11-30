package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Falsification suite for {@link EffectiveWeightCalculator}.
 *
 * <p>This suite does not try to confirm that the calculator works. It tries to
 * break it: every tier is attacked with multipliers the original brief never
 * enumerated (zero, fractional, huge, negative, NaN, null) and the only
 * acceptable outcomes are (a) a result at or below the tier ceiling, or
 * (b) a typed {@link WeightValidationException} naming the offending field.
 *
 * <p>The matrix is deliberately explicit so the number of tested combinations
 * is a fact of the source, not an inference from a loop bound.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The full multiplier matrix from the acceptance criteria.
     *
     * <p>Each entry is {label, value}. A null value means "no multiplier supplied".
     */
    static Stream<Arguments> multiplierMatrix() {
        return Stream.of(
                Arguments.of("zero", 0.0d),
                Arguments.of("one", 1.0d),
                Arguments.of("one-and-a-half", 1.5d),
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

    /** Multipliers that must be rejected with a coded validation error. */
    static Stream<Arguments> rejectedMultipliers() {
        return Stream.of(
                Arguments.of("negative", -1.0d),
                Arguments.of("negative-large", -1_000_000.0d),
                Arguments.of("nan", Double.NaN),
                Arguments.of("positive-infinity", Double.POSITIVE_INFINITY),
                Arguments.of("negative-infinity", Double.NEGATIVE_INFINITY),
                Arguments.of("null", null));
    }

    /** Multipliers that must be accepted and clamped to the tier ceiling. */
    static Stream<Arguments> acceptedMultipliers() {
        return Stream.of(
                Arguments.of("zero", 0.0d),
                Arguments.of("one", 1.0d),
                Arguments.of("one-and-a-half", 1.5d),
                Arguments.of("two", 2.0d),
                Arguments.of("ten", 10.0d),
                Arguments.of("one-million", 1_000_000.0d));
    }

    @Nested
    @DisplayName("T1 hard ceiling of 1.5 is unreachable from above")
    class T1Ceiling {

        @ParameterizedTest(name = "T1 with multiplier {0} never exceeds 1.5")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void t1NeverExceedsCeiling(String label, Double multiplier) {
            double result = calculator.compute(Tier.T1, multiplier);
            assertTrue(result <= 1.5d,
                    "T1 ceiling breached: multiplier=" + label + " produced " + result);
            assertTrue(result >= 0.0d,
                    "T1 produced a negative weight: multiplier=" + label + " produced " + result);
        }

        @ParameterizedTest(name = "T1 with multiplier {0} is rejected")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#rejectedMultipliers")
        void t1RejectsInvalidMultiplier(String label, Double multiplier) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T1, multiplier),
                    "T1 accepted an invalid multiplier: " + label);
            assertEquals("multiplier", error.field(),
                    "T1 rejection must be coded against the multiplier field");
        }

        @Test
        @DisplayName("T1 saturates exactly at 1.5 for any multiplier at or above 1.5")
        void t1SaturatesExactlyAtCeiling() {
            assertEquals(1.5d, calculator.compute(Tier.T1, 1.5d), 0.0d);
            assertEquals(1.5d, calculator.compute(Tier.T1, 2.0d), 0.0d);
            assertEquals(1.5d, calculator.compute(Tier.T1, 10.0d), 0.0d);
            assertEquals(1.5d, calculator.compute(Tier.T1, 1_000_000.0d), 0.0d);
            assertEquals(1.5d, calculator.compute(Tier.T1, Double.MAX_VALUE), 0.0d);
        }
    }

    @Nested
    @DisplayName("T2 ceiling of 4.0 holds under the same matrix")
    class T2Ceiling {

        @ParameterizedTest(name = "T2 with multiplier {0} never exceeds 4.0")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void t2NeverExceedsCeiling(String label, Double multiplier) {
            double result = calculator.compute(Tier.T2, multiplier);
            assertTrue(result <= 4.0d,
                    "T2 ceiling breached: multiplier=" + label + " produced " + result);
            assertTrue(result >= 0.0d,
                    "T2 produced a negative weight: multiplier=" + label + " produced " + result);
        }

        @ParameterizedTest(name = "T2 with multiplier {0} is rejected")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#rejectedMultipliers")
        void t2RejectsInvalidMultiplier(String label, Double multiplier) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T2, multiplier),
                    "T2 accepted an invalid multiplier: " + label);
            assertEquals("multiplier", error.field());
        }

        @Test
        @DisplayName("T2 saturates exactly at 4.0 for any multiplier at or above 1.6")
        void t2SaturatesExactlyAtCeiling() {
            assertEquals(4.0d, calculator.compute(Tier.T2, 1.6d), 0.0d);
            assertEquals(4.0d, calculator.compute(Tier.T2, 2.0d), 0.0d);
            assertEquals(4.0d, calculator.compute(Tier.T2, 10.0d), 0.0d);
            assertEquals(4.0d, calculator.compute(Tier.T2, 1_000_000.0d), 0.0d);
        }
    }

    @Nested
    @DisplayName("T3 ceiling of 8.0 holds under the same matrix")
    class T3Ceiling {

        @ParameterizedTest(name = "T3 with multiplier {0} never exceeds 8.0")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void t3NeverExceedsCeiling(String label, Double multiplier) {
            double result = calculator.compute(Tier.T3, multiplier);
            assertTrue(result <= 8.0d,
                    "T3 ceiling breached: multiplier=" + label + " produced " + result);
            assertTrue(result >= 0.0d,
                    "T3 produced a negative weight: multiplier=" + label + " produced " + result);
        }

        @ParameterizedTest(name = "T3 with multiplier {0} is rejected")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#rejectedMultipliers")
        void t3RejectsInvalidMultiplier(String label, Double multiplier) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T3, multiplier),
                    "T3 accepted an invalid multiplier: " + label);
            assertEquals("multiplier", error.field());
        }

        @Test
        @DisplayName("T3 saturates exactly at 8.0 for any multiplier at or above 1.6")
        void t3SaturatesExactlyAtCeiling() {
            assertEquals(8.0d, calculator.compute(Tier.T3, 1.6d), 0.0d);
            assertEquals(8.0d, calculator.compute(Tier.T3, 2.0d), 0.0d);
            assertEquals(8.0d, calculator.compute(Tier.T3, 10.0d), 0.0d);
            assertEquals(8.0d, calculator.compute(Tier.T3, 1_000_000.0d), 0.0d);
        }
    }

    @Nested
    @DisplayName("Tier order T3 >> T2 >> T1 survives clamping")
    class TierOrder {

        @ParameterizedTest(name = "tier order holds at multiplier {0}")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void tierOrderIsStrictlyDescending(String label, Double multiplier) {
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);
            assertTrue(t3 > t2,
                    "T3 must outrank T2 at multiplier " + label + " but got T3=" + t3 + " T2=" + t2);
            assertTrue(t2 > t1,
                    "T2 must outrank T1 at multiplier " + label + " but got T2=" + t2 + " T1=" + t1);
        }
    }

    @Nested
    @DisplayName("Null tier is rejected with a coded error")
    class NullTier {

        @ParameterizedTest(name = "null tier with multiplier {0} is rejected")
        @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
        void nullTierIsRejected(double multiplier) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(null, multiplier));
            assertEquals("tier", error.field());
        }
    }

    @Nested
    @DisplayName("Determinism: identical inputs give bit-identical results")
    class Determinism {

        @ParameterizedTest(name = "repeated resolution at multiplier {0} is bit-identical")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void repeatedResolutionIsBitIdentical(String label, Double multiplier) {
            for (Tier tier : Tier.values()) {
                double first = calculator.compute(tier, multiplier);
                double second = calculator.compute(tier, multiplier);
                assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                        "Non-deterministic result for " + tier + " at multiplier " + label);
            }
        }
    }

    @Test
    @DisplayName("The tested matrix is at least 12 multipliers x 3 tiers")
    void matrixSizeIsReported() {
        long matrixSize = multiplierMatrix().count() * Tier.values().length;
        assertTrue(matrixSize >= 36,
                "Falsification matrix shrank below the required size: " + matrixSize);
    }
}
