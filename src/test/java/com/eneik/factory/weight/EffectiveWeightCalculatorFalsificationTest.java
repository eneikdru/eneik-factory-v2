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
 * break it: extreme multipliers, malformed multipliers, and the tier ordering
 * invariant are attacked directly. A green run is a failed attempt at
 * falsification, not a proof of correctness.
 *
 * <p>Invariants under attack:
 * <ul>
 *   <li>T1 can never exceed 1.5 under any accepted multiplier.</li>
 *   <li>T2 can never exceed 4.0, T3 can never exceed 8.0.</li>
 *   <li>Every rejected multiplier produces the coded validation error.</li>
 *   <li>The same inputs always produce a bit-identical result.</li>
 * </ul>
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The accepted half of the falsification matrix: zero, identity, the exact
     * T1 ceiling boundary, values that would overshoot every ceiling, and a
     * value large enough to overflow a naive multiplication.
     */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(
                0.0d,
                1.0d,
                1.5d,
                2.0d,
                10.0d,
                1_000_000.0d,
                Double.MAX_VALUE);
    }

    /**
     * The rejected half of the falsification matrix: negative, NaN, and null.
     * Each must raise the typed validation error, never be silently clamped.
     */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0d, -0.0001d, Double.NaN, null);
    }

    @Nested
    @DisplayName("T1 hard ceiling is unbreakable")
    class T1Ceiling {

        @ParameterizedTest(name = "T1 with multiplier {0} stays at or below 1.5")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void t1NeverExceedsCeiling(double multiplier) {
            double effective = calculator.compute(Tier.T1, multiplier);

            assertTrue(effective <= 1.5d,
                    "T1 effective weight " + effective + " exceeded hard ceiling 1.5 for multiplier " + multiplier);
            assertTrue(effective >= 0.0d,
                    "T1 effective weight " + effective + " went negative for multiplier " + multiplier);
        }

        @Test
        @DisplayName("T1 saturates exactly at 1.5 for any multiplier at or above 1.5")
        void t1SaturatesAtCeiling() {
            assertEquals(1.5d, calculator.compute(Tier.T1, 1.5d), 0.0d);
            assertEquals(1.5d, calculator.compute(Tier.T1, 2.0d), 0.0d);
            assertEquals(1.5d, calculator.compute(Tier.T1, 10.0d), 0.0d);
            assertEquals(1.5d, calculator.compute(Tier.T1, 1_000_000.0d), 0.0d);
            assertEquals(1.5d, calculator.compute(Tier.T1, Double.MAX_VALUE), 0.0d);
        }

        @Test
        @DisplayName("T1 with multiplier 0 is exactly 0, not the ceiling")
        void t1ZeroMultiplierIsZero() {
            assertEquals(0.0d, calculator.compute(Tier.T1, 0.0d), 0.0d);
        }
    }

    @Nested
    @DisplayName("T2 and T3 ceilings hold under the same matrix")
    class HigherTierCeilings {

        @ParameterizedTest(name = "T2 with multiplier {0} stays at or below 4.0")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void t2NeverExceedsCeiling(double multiplier) {
            double effective = calculator.compute(Tier.T2, multiplier);

            assertTrue(effective <= 4.0d,
                    "T2 effective weight " + effective + " exceeded ceiling 4.0 for multiplier " + multiplier);
            assertTrue(effective >= 0.0d,
                    "T2 effective weight " + effective + " went negative for multiplier " + multiplier);
        }

        @ParameterizedTest(name = "T3 with multiplier {0} stays at or below 8.0")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void t3NeverExceedsCeiling(double multiplier) {
            double effective = calculator.compute(Tier.T3, multiplier);

            assertTrue(effective <= 8.0d,
                    "T3 effective weight " + effective + " exceeded ceiling 8.0 for multiplier " + multiplier);
            assertTrue(effective >= 0.0d,
                    "T3 effective weight " + effective + " went negative for multiplier " + multiplier);
        }

        @Test
        @DisplayName("T2 saturates at 4.0 and T3 saturates at 8.0 for extreme multipliers")
        void higherTiersSaturateAtTheirCeilings() {
            assertEquals(4.0d, calculator.compute(Tier.T2, 10.0d), 0.0d);
            assertEquals(4.0d, calculator.compute(Tier.T2, 1_000_000.0d), 0.0d);
            assertEquals(8.0d, calculator.compute(Tier.T3, 10.0d), 0.0d);
            assertEquals(8.0d, calculator.compute(Tier.T3, 1_000_000.0d), 0.0d);
        }
    }

    @Nested
    @DisplayName("Tier order is preserved for every accepted multiplier")
    class TierOrder {

        @ParameterizedTest(name = "T1 <= T2 <= T3 for multiplier {0}")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void tierOrderIsMonotonic(double multiplier) {
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);

            assertTrue(t1 <= t2,
                    "Tier order violated: T1=" + t1 + " > T2=" + t2 + " for multiplier " + multiplier);
            assertTrue(t2 <= t3,
                    "Tier order violated: T2=" + t2 + " > T3=" + t3 + " for multiplier " + multiplier);
        }
    }

    @Nested
    @DisplayName("Rejected multipliers raise the coded validation error")
    class RejectedInputs {

        @ParameterizedTest(name = "multiplier {0} is rejected with field=multiplier")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#rejectedMultipliers")
        void rejectedMultiplierRaisesTypedError(Double multiplier) {
            WeightValidationException error = assertThrows(
                    WeightValidationException.class,
                    () -> calculator.compute(Tier.T1, multiplier),
                    "multiplier " + multiplier + " was accepted instead of rejected");

            assertEquals("multiplier", error.field(),
                    "validation error must be coded against the multiplier field");
        }

        @ParameterizedTest(name = "multiplier {0} is rejected for T2 and T3 as well")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#rejectedMultipliers")
        void rejectedMultiplierRaisesTypedErrorForAllTiers(Double multiplier) {
            assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T2, multiplier));
            assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T3, multiplier));
        }

        @Test
        @DisplayName("infinite multipliers are rejected, not clamped")
        void infiniteMultiplierIsRejected() {
            WeightValidationException positive = assertThrows(
                    WeightValidationException.class,
                    () -> calculator.compute(Tier.T1, Double.POSITIVE_INFINITY));
            assertEquals("multiplier", positive.field());

            WeightValidationException negative = assertThrows(
                    WeightValidationException.class,
                    () -> calculator.compute(Tier.T1, Double.NEGATIVE_INFINITY));
            assertEquals("multiplier", negative.field());
        }

        @Test
        @DisplayName("a null tier is rejected with field=tier")
        void nullTierIsRejected() {
            WeightValidationException error = assertThrows(
                    WeightValidationException.class,
                    () -> calculator.compute(null, 1.0d));

            assertEquals("tier", error.field());
        }
    }

    @Nested
    @DisplayName("Resolution is deterministic")
    class Determinism {

        @ParameterizedTest(name = "multiplier {0} resolves bit-identically twice")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void sameInputProducesBitIdenticalResult(double multiplier) {
            for (Tier tier : Tier.values()) {
                double first = calculator.compute(tier, multiplier);
                double second = calculator.compute(tier, multiplier);

                assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                        "non-deterministic result for " + tier + " with multiplier " + multiplier);
            }
        }
    }

    @Nested
    @DisplayName("Tier constants are the single source of truth")
    class TierConstants {

        @Test
        @DisplayName("declared base weights and ceilings match the contract")
        void tierConstantsMatchContract() {
            assertEquals(1.0d, Tier.T1.baseWeight(), 0.0d);
            assertEquals(1.5d, Tier.T1.ceiling(), 0.0d);
            assertEquals(2.5d, Tier.T2.baseWeight(), 0.0d);
            assertEquals(4.0d, Tier.T2.ceiling(), 0.0d);
            assertEquals(5.0d, Tier.T3.baseWeight(), 0.0d);
            assertEquals(8.0d, Tier.T3.ceiling(), 0.0d);
        }

        @ParameterizedTest(name = "{0} base weight is strictly below its ceiling")
        @ValueSource(strings = {"T1", "T2", "T3"})
        void baseWeightIsBelowCeiling(String tierName) {
            Tier tier = Tier.valueOf(tierName);
            assertTrue(tier.baseWeight() < tier.ceiling(),
                    tier + " base weight must be strictly below its ceiling");
        }
    }
}
