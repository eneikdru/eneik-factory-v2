package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Falsification suite for {@link EffectiveWeightCalculator}.
 *
 * <p>This suite does not try to confirm that the calculator works. It tries to
 * break the two invariants the brief declares:
 * <ol>
 *   <li>no tier can ever exceed its hard ceiling, for any multiplier, including
 *       values the brief never enumerated (1e6, 1e300, subnormal, negative, NaN, null);</li>
 *   <li>invalid input is rejected with the coded {@link WeightValidationException},
 *       never silently clamped.</li>
 * </ol>
 *
 * <p>Every assertion compares against the value actually returned by the
 * calculator; nothing is mocked.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The multiplier matrix from the acceptance criteria, plus adversarial
     * values the brief never enumerated.
     */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(
                0.0d,
                1.0d,
                1.5d,
                2.0d,
                10.0d,
                1.0e6d,
                1.0e300d,
                Double.MAX_VALUE,
                Double.MIN_VALUE,
                0.5d,
                3.0d);
    }

    static Stream<Double> rejectedMultipliers() {
        return Stream.of(
                -0.0001d,
                -1.0d,
                -1.0e6d,
                Double.NEGATIVE_INFINITY,
                Double.POSITIVE_INFINITY,
                Double.NaN);
    }

    @Nested
    @DisplayName("T1 hard ceiling of 1.5 is never exceeded")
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

        @Test
        @DisplayName("T1 saturates exactly at 1.5 for any multiplier at or above 1.5")
        void t1SaturatesAtCeiling() {
            assertEquals(1.5d, calculator.compute(Tier.T1, 1.5d), 0.0d);
            assertEquals(1.5d, calculator.compute(Tier.T1, 2.0d), 0.0d);
            assertEquals(1.5d, calculator.compute(Tier.T1, 1.0e6d), 0.0d);
            assertEquals(1.5d, calculator.compute(Tier.T1, Double.MAX_VALUE), 0.0d);
        }

        @Test
        @DisplayName("T1 with multiplier 0 yields exactly 0.0")
        void t1ZeroMultiplier() {
            assertEquals(0.0d, calculator.compute(Tier.T1, 0.0d), 0.0d);
        }
    }

    @Nested
    @DisplayName("T2 ceiling of 4.0 is never exceeded")
    class T2Ceiling {

        @ParameterizedTest(name = "T2 with multiplier {0} stays at or below 4.0")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void t2NeverExceedsCeiling(double multiplier) {
            double result = calculator.compute(Tier.T2, multiplier);
            assertTrue(result <= 4.0d,
                    "T2 exceeded its ceiling: multiplier=" + multiplier + " produced " + result);
        }

        @Test
        @DisplayName("T2 saturates exactly at 4.0 for any multiplier at or above 1.6")
        void t2SaturatesAtCeiling() {
            assertEquals(4.0d, calculator.compute(Tier.T2, 1.6d), 0.0d);
            assertEquals(4.0d, calculator.compute(Tier.T2, 2.0d), 0.0d);
            assertEquals(4.0d, calculator.compute(Tier.T2, 1.0e6d), 0.0d);
            assertEquals(4.0d, calculator.compute(Tier.T2, Double.MAX_VALUE), 0.0d);
        }
    }

    @Nested
    @DisplayName("T3 ceiling of 8.0 is never exceeded")
    class T3Ceiling {

        @ParameterizedTest(name = "T3 with multiplier {0} stays at or below 8.0")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void t3NeverExceedsCeiling(double multiplier) {
            double result = calculator.compute(Tier.T3, multiplier);
            assertTrue(result <= 8.0d,
                    "T3 exceeded its ceiling: multiplier=" + multiplier + " produced " + result);
        }

        @Test
        @DisplayName("T3 saturates exactly at 8.0 for any multiplier at or above 1.6")
        void t3SaturatesAtCeiling() {
            assertEquals(8.0d, calculator.compute(Tier.T3, 1.6d), 0.0d);
            assertEquals(8.0d, calculator.compute(Tier.T3, 2.0d), 0.0d);
            assertEquals(8.0d, calculator.compute(Tier.T3, 1.0e6d), 0.0d);
            assertEquals(8.0d, calculator.compute(Tier.T3, Double.MAX_VALUE), 0.0d);
        }
    }

    @Nested
    @DisplayName("Tier order T3 > T2 > T1 holds under every accepted multiplier")
    class TierOrder {

        @ParameterizedTest(name = "tier order holds for multiplier {0}")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void tierOrderIsPreserved(double multiplier) {
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);
            assertTrue(t3 >= t2, "T3 < T2 for multiplier " + multiplier + ": " + t3 + " < " + t2);
            assertTrue(t2 >= t1, "T2 < T1 for multiplier " + multiplier + ": " + t2 + " < " + t1);
        }
    }

    @Nested
    @DisplayName("Invalid multipliers are rejected with the coded validation error")
    class Rejection {

        @ParameterizedTest(name = "multiplier {0} is rejected")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#rejectedMultipliers")
        void invalidMultiplierIsRejected(double multiplier) {
            WeightValidationException ex = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T1, multiplier),
                    "multiplier " + multiplier + " should have been rejected");
            assertEquals("multiplier", ex.field(),
                    "rejection must be coded against the multiplier field");
        }

        @Test
        @DisplayName("null multiplier is rejected")
        void nullMultiplierIsRejected() {
            WeightValidationException ex = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T1, null));
            assertEquals("multiplier", ex.field());
        }

        @Test
        @DisplayName("null tier is rejected")
        void nullTierIsRejected() {
            WeightValidationException ex = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(null, 1.0d));
            assertEquals("tier", ex.field());
        }

        @ParameterizedTest(name = "rejection is identical for every tier at multiplier {0}")
        @ValueSource(doubles = {-1.0d, Double.NaN, Double.POSITIVE_INFINITY})
        void rejectionIsTierIndependent(double multiplier) {
            for (Tier tier : Tier.values()) {
                assertThrows(WeightValidationException.class,
                        () -> calculator.compute(tier, multiplier),
                        "tier " + tier + " accepted invalid multiplier " + multiplier);
            }
        }
    }

    @Nested
    @DisplayName("Determinism: identical inputs produce bit-identical results")
    class Determinism {

        @ParameterizedTest(name = "repeated computation is bit-identical for multiplier {0}")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void repeatedComputationIsBitIdentical(double multiplier) {
            for (Tier tier : Tier.values()) {
                double first = calculator.compute(tier, multiplier);
                double second = calculator.compute(tier, multiplier);
                assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                        "non-deterministic result for tier " + tier + " and multiplier " + multiplier);
            }
        }
    }
}
