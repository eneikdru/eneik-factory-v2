package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Falsification suite for {@link EffectiveWeightCalculator}.
 *
 * <p>This suite does not try to confirm that the calculator works. It tries to
 * break the two invariants the epic depends on:
 * <ol>
 *   <li>no tier can ever exceed its hard ceiling, for any multiplier;</li>
 *   <li>invalid multipliers are rejected with a coded validation error, never
 *       silently clamped or coerced.</li>
 * </ol>
 *
 * <p>The multiplier matrix is the one named in the acceptance criteria
 * (0, 1, 1.5, 2, 10, 1e6, negative, NaN, null) plus {@code +Infinity} and
 * {@code -Infinity}, which the brief never enumerated but which a hostile
 * caller can trivially supply.
 *
 * <p>Deterministic by construction: no randomness, no clock, no JSON boundary.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * Accepted multipliers: finite and non-negative. Every one of these must
     * produce a result at or below the tier ceiling.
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
     * Rejected multipliers: negative, NaN, infinite, or null. Every one of
     * these must raise a {@link WeightValidationException} on the
     * {@code multiplier} field.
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

    @Nested
    @DisplayName("T1 hard ceiling of 1.5 is unbreakable")
    class T1Ceiling {

        @ParameterizedTest(name = "T1 with multiplier {0} stays at or below 1.5")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void t1NeverExceedsCeiling(double multiplier) {
            double result = calculator.compute(Tier.T1, multiplier);
            assertTrue(result <= 1.5d,
                    "T1 exceeded its hard ceiling: multiplier=" + multiplier + " produced " + result);
            assertTrue(result >= 0.0d,
                    "T1 produced a negative weight: multiplier=" + multiplier + " produced " + result);
        }

        @ParameterizedTest(name = "T1 with multiplier {0} is rejected with a coded error")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#rejectedMultipliers")
        void t1RejectsInvalidMultiplier(Double multiplier) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T1, multiplier));
            assertEquals("multiplier", error.field(),
                    "rejection must be coded on the multiplier field");
        }

        @ParameterizedTest(name = "T1 with multiplier {0} clamps exactly to 1.5")
        @ValueSource(doubles = {1.5d, 2.0d, 10.0d, 1_000_000.0d})
        void t1ClampsExactlyToCeiling(double multiplier) {
            assertEquals(1.5d, calculator.compute(Tier.T1, multiplier), 0.0d,
                    "T1 must clamp exactly to its ceiling for multiplier " + multiplier);
        }
    }

    @Nested
    @DisplayName("T2 ceiling of 4.0 is unbreakable")
    class T2Ceiling {

        @ParameterizedTest(name = "T2 with multiplier {0} stays at or below 4.0")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void t2NeverExceedsCeiling(double multiplier) {
            double result = calculator.compute(Tier.T2, multiplier);
            assertTrue(result <= 4.0d,
                    "T2 exceeded its ceiling: multiplier=" + multiplier + " produced " + result);
            assertTrue(result >= 0.0d,
                    "T2 produced a negative weight: multiplier=" + multiplier + " produced " + result);
        }

        @ParameterizedTest(name = "T2 with multiplier {0} is rejected with a coded error")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#rejectedMultipliers")
        void t2RejectsInvalidMultiplier(Double multiplier) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T2, multiplier));
            assertEquals("multiplier", error.field());
        }

        @ParameterizedTest(name = "T2 with multiplier {0} clamps exactly to 4.0")
        @ValueSource(doubles = {2.0d, 10.0d, 1_000_000.0d})
        void t2ClampsExactlyToCeiling(double multiplier) {
            assertEquals(4.0d, calculator.compute(Tier.T2, multiplier), 0.0d);
        }
    }

    @Nested
    @DisplayName("T3 ceiling of 8.0 is unbreakable")
    class T3Ceiling {

        @ParameterizedTest(name = "T3 with multiplier {0} stays at or below 8.0")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void t3NeverExceedsCeiling(double multiplier) {
            double result = calculator.compute(Tier.T3, multiplier);
            assertTrue(result <= 8.0d,
                    "T3 exceeded its ceiling: multiplier=" + multiplier + " produced " + result);
            assertTrue(result >= 0.0d,
                    "T3 produced a negative weight: multiplier=" + multiplier + " produced " + result);
        }

        @ParameterizedTest(name = "T3 with multiplier {0} is rejected with a coded error")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#rejectedMultipliers")
        void t3RejectsInvalidMultiplier(Double multiplier) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T3, multiplier));
            assertEquals("multiplier", error.field());
        }

        @ParameterizedTest(name = "T3 with multiplier {0} clamps exactly to 8.0")
        @ValueSource(doubles = {2.0d, 10.0d, 1_000_000.0d})
        void t3ClampsExactlyToCeiling(double multiplier) {
            assertEquals(8.0d, calculator.compute(Tier.T3, multiplier), 0.0d);
        }
    }

    @Nested
    @DisplayName("Tier order T3 >> T2 >> T1 holds at the ceiling")
    class TierOrder {

        @ParameterizedTest(name = "tier order holds for multiplier {0}")
        @ValueSource(doubles = {1.0d, 2.0d, 10.0d, 1_000_000.0d})
        void ceilingsAreStrictlyOrdered(double multiplier) {
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);
            assertTrue(t3 > t2, "T3 must outrank T2 at multiplier " + multiplier);
            assertTrue(t2 > t1, "T2 must outrank T1 at multiplier " + multiplier);
        }
    }

    @Nested
    @DisplayName("Null tier is a coded validation error")
    class NullTier {

        @ParameterizedTest(name = "null tier with multiplier {0} is rejected")
        @ValueSource(doubles = {0.0d, 1.0d, 10.0d})
        void nullTierIsRejected(double multiplier) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(null, multiplier));
            assertEquals("tier", error.field());
        }
    }

    @Nested
    @DisplayName("Determinism: identical inputs produce bit-identical results")
    class Determinism {

        @ParameterizedTest(name = "repeat resolution for multiplier {0} is bit-identical")
        @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
        void repeatedResolutionIsBitIdentical(double multiplier) {
            for (Tier tier : Tier.values()) {
                double first = calculator.compute(tier, multiplier);
                double second = calculator.compute(tier, multiplier);
                assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                        "non-deterministic result for " + tier + " at multiplier " + multiplier);
            }
        }
    }
}
