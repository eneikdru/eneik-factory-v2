package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Falsification suite for {@link EffectiveWeightCalculator}.
 *
 * <p>Purpose: actively try to break the tier ceilings with multipliers the
 * original brief never enumerated. A green run here is a failed falsification
 * attempt, not a proof of correctness.
 *
 * <p>Matrix size: 3 tiers x 6 accepted multipliers = 18 ceiling assertions,
 * plus 3 tiers x 3 rejected multipliers = 9 coded-error assertions, plus
 * 2 null-argument assertions = 29 executed cases.
 */
class EffectiveWeightCalculatorFalsificationTest {

    /** Absolute tolerance for double comparisons of clamped weights. */
    private static final double EPSILON = 1.0e-9d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /** Accepted multipliers: zero, identity, boundary, above-base, large, extreme. */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1.0e6d);
    }

    /** Rejected multipliers: negative, NaN, positive infinity. */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0d, -0.0001d, Double.NaN, Double.POSITIVE_INFINITY);
    }

    @Nested
    @DisplayName("T1 hard ceiling of 1.5 is never exceeded")
    class T1Ceiling {

        @ParameterizedTest(name = "T1 with multiplier {0} stays at or below 1.5")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void t1NeverExceedsCeiling(double multiplier) {
            double effective = calculator.compute(Tier.T1, multiplier);

            assertTrue(effective <= Tier.T1.ceiling() + EPSILON,
                    "T1 effective weight " + effective + " exceeded ceiling 1.5 for multiplier " + multiplier);
            assertTrue(effective >= 0.0d,
                    "T1 effective weight must never be negative, got " + effective);
        }

        @ParameterizedTest(name = "T1 with multiplier {0} is clamped to exactly 1.5")
        @ValueSource(doubles = {1.5d, 2.0d, 10.0d, 1.0e6d})
        void t1SaturatesAtCeiling(double multiplier) {
            assertEquals(Tier.T1.ceiling(), calculator.compute(Tier.T1, multiplier), EPSILON,
                    "T1 must saturate at its hard ceiling for multiplier " + multiplier);
        }

        @ParameterizedTest(name = "T1 with multiplier {0} is rejected with a coded error")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#rejectedMultipliers")
        void t1RejectsMalformedMultiplier(double multiplier) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T1, multiplier));
            assertEquals("multiplier", error.field(),
                    "rejected multiplier must be attributed to the multiplier field");
        }
    }

    @Nested
    @DisplayName("T2 ceiling of 4.0 is never exceeded")
    class T2Ceiling {

        @ParameterizedTest(name = "T2 with multiplier {0} stays at or below 4.0")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void t2NeverExceedsCeiling(double multiplier) {
            double effective = calculator.compute(Tier.T2, multiplier);

            assertTrue(effective <= Tier.T2.ceiling() + EPSILON,
                    "T2 effective weight " + effective + " exceeded ceiling 4.0 for multiplier " + multiplier);
            assertTrue(effective >= 0.0d,
                    "T2 effective weight must never be negative, got " + effective);
        }

        @ParameterizedTest(name = "T2 with multiplier {0} is rejected with a coded error")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#rejectedMultipliers")
        void t2RejectsMalformedMultiplier(double multiplier) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T2, multiplier));
            assertEquals("multiplier", error.field());
        }
    }

    @Nested
    @DisplayName("T3 ceiling of 8.0 is never exceeded")
    class T3Ceiling {

        @ParameterizedTest(name = "T3 with multiplier {0} stays at or below 8.0")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void t3NeverExceedsCeiling(double multiplier) {
            double effective = calculator.compute(Tier.T3, multiplier);

            assertTrue(effective <= Tier.T3.ceiling() + EPSILON,
                    "T3 effective weight " + effective + " exceeded ceiling 8.0 for multiplier " + multiplier);
            assertTrue(effective >= 0.0d,
                    "T3 effective weight must never be negative, got " + effective);
        }

        @ParameterizedTest(name = "T3 with multiplier {0} is rejected with a coded error")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#rejectedMultipliers")
        void t3RejectsMalformedMultiplier(double multiplier) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T3, multiplier));
            assertEquals("multiplier", error.field());
        }
    }

    @Nested
    @DisplayName("Tier order T3 > T2 > T1 holds under every accepted multiplier")
    class TierOrder {

        @ParameterizedTest(name = "tier order preserved for multiplier {0}")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void tierOrderIsStrictlyDescending(double multiplier) {
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);

            assertTrue(t3 > t2, "T3 (" + t3 + ") must exceed T2 (" + t2 + ") for multiplier " + multiplier);
            assertTrue(t2 > t1, "T2 (" + t2 + ") must exceed T1 (" + t1 + ") for multiplier " + multiplier);
        }
    }

    @Nested
    @DisplayName("Null arguments are rejected with coded errors")
    class NullArguments {

        @ParameterizedTest(name = "null tier is rejected for multiplier {0}")
        @ValueSource(doubles = {0.0d, 1.0d, 1.0e6d})
        void nullTierIsRejected(double multiplier) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(null, multiplier));
            assertEquals("tier", error.field());
        }

        @ParameterizedTest(name = "null multiplier is rejected for tier {0}")
        @org.junit.jupiter.params.provider.EnumSource(Tier.class)
        void nullMultiplierIsRejected(Tier tier) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(tier, null));
            assertEquals("multiplier", error.field());
        }
    }

    @Nested
    @DisplayName("Determinism: identical inputs yield bit-identical results")
    class Determinism {

        @ParameterizedTest(name = "repeated computation is stable for multiplier {0}")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void repeatedComputationIsStable(double multiplier) {
            for (Tier tier : Tier.values()) {
                double first = calculator.compute(tier, multiplier);
                double second = calculator.compute(tier, multiplier);
                assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                        "computation for " + tier + " must be bit-identical across calls");
            }
        }
    }
}
