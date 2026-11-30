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
 * break it: extreme multipliers, malformed multipliers, and tier combinations
 * the original brief never enumerated. A green run here is a failed
 * falsification attempt, not a proof of correctness.
 *
 * <p>Matrix size: 3 tiers x 7 accepted multipliers = 21 accepted cases, plus
 * 3 tiers x 4 rejected multipliers = 12 rejected cases, plus ordering and
 * determinism invariants. The matrix size is asserted so the CI report can
 * state it.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private static final double TOLERANCE = 1e-9d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /** Accepted multipliers: the extremes the brief enumerates plus the ones it does not. */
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

    /** Rejected multipliers: negative, NaN, null, and the infinities. */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(
                -1.0d,
                -0.000_001d,
                Double.NaN,
                Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY,
                null);
    }

    @Test
    @DisplayName("the falsification matrix is non-trivial and its size is stated")
    void matrixSizeIsStated() {
        long accepted = acceptedMultipliers().count();
        long rejected = rejectedMultipliers().count();
        long tiers = Tier.values().length;

        assertEquals(7L, accepted, "accepted multiplier matrix changed unexpectedly");
        assertEquals(6L, rejected, "rejected multiplier matrix changed unexpectedly");
        assertEquals(3L, tiers, "tier matrix changed unexpectedly");

        long total = (accepted + rejected) * tiers;
        assertEquals(39L, total, "falsification matrix size must be reported as 39 cases");
    }

    @Nested
    @DisplayName("T1 hard ceiling of 1.5 is never exceeded")
    class T1Ceiling {

        @ParameterizedTest(name = "T1 with multiplier {0} stays at or below 1.5")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void t1NeverExceedsCeiling(Double multiplier) {
            double result = calculator.compute(Tier.T1, multiplier);

            assertTrue(result <= 1.5d + TOLERANCE,
                    "T1 exceeded its hard ceiling of 1.5 for multiplier " + multiplier
                            + " (got " + result + ")");
            assertTrue(result >= 0.0d,
                    "T1 produced a negative weight for multiplier " + multiplier);
        }

        @Test
        @DisplayName("T1 saturates exactly at 1.5 for every multiplier above 1.5")
        void t1SaturatesExactlyAtCeiling() {
            assertEquals(1.5d, calculator.compute(Tier.T1, 1.5d), TOLERANCE);
            assertEquals(1.5d, calculator.compute(Tier.T1, 2.0d), TOLERANCE);
            assertEquals(1.5d, calculator.compute(Tier.T1, 10.0d), TOLERANCE);
            assertEquals(1.5d, calculator.compute(Tier.T1, 1_000_000.0d), TOLERANCE);
            assertEquals(1.5d, calculator.compute(Tier.T1, Double.MAX_VALUE), TOLERANCE);
        }
    }

    @Nested
    @DisplayName("T2 ceiling of 4.0 and T3 ceiling of 8.0 are never exceeded")
    class UpperTierCeilings {

        @ParameterizedTest(name = "T2 with multiplier {0} stays at or below 4.0")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void t2NeverExceedsCeiling(Double multiplier) {
            double result = calculator.compute(Tier.T2, multiplier);

            assertTrue(result <= 4.0d + TOLERANCE,
                    "T2 exceeded its ceiling of 4.0 for multiplier " + multiplier
                            + " (got " + result + ")");
        }

        @ParameterizedTest(name = "T3 with multiplier {0} stays at or below 8.0")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void t3NeverExceedsCeiling(Double multiplier) {
            double result = calculator.compute(Tier.T3, multiplier);

            assertTrue(result <= 8.0d + TOLERANCE,
                    "T3 exceeded its ceiling of 8.0 for multiplier " + multiplier
                            + " (got " + result + ")");
        }

        @Test
        @DisplayName("T2 and T3 saturate exactly at their ceilings under extreme multipliers")
        void upperTiersSaturateExactlyAtCeiling() {
            assertEquals(4.0d, calculator.compute(Tier.T2, 1_000_000.0d), TOLERANCE);
            assertEquals(4.0d, calculator.compute(Tier.T2, Double.MAX_VALUE), TOLERANCE);
            assertEquals(8.0d, calculator.compute(Tier.T3, 1_000_000.0d), TOLERANCE);
            assertEquals(8.0d, calculator.compute(Tier.T3, Double.MAX_VALUE), TOLERANCE);
        }
    }

    @Nested
    @DisplayName("rejected multipliers produce the coded validation error")
    class RejectedMultipliers {

        @ParameterizedTest(name = "T1 rejects multiplier {0} with a coded error")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#rejectedMultipliers")
        void t1RejectsMalformedMultiplier(Double multiplier) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T1, multiplier),
                    "T1 accepted a malformed multiplier: " + multiplier);

            assertEquals("multiplier", error.field(),
                    "the coded error must name the offending field");
        }

        @ParameterizedTest(name = "T2 rejects multiplier {0} with a coded error")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#rejectedMultipliers")
        void t2RejectsMalformedMultiplier(Double multiplier) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T2, multiplier),
                    "T2 accepted a malformed multiplier: " + multiplier);

            assertEquals("multiplier", error.field());
        }

        @ParameterizedTest(name = "T3 rejects multiplier {0} with a coded error")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#rejectedMultipliers")
        void t3RejectsMalformedMultiplier(Double multiplier) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T3, multiplier),
                    "T3 accepted a malformed multiplier: " + multiplier);

            assertEquals("multiplier", error.field());
        }

        @Test
        @DisplayName("a null tier is rejected with a coded error naming the tier")
        void nullTierIsRejected() {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(null, 1.0d));

            assertEquals("tier", error.field());
        }
    }

    @Nested
    @DisplayName("tier order T3 >> T2 >> T1 holds for every accepted multiplier")
    class TierOrdering {

        @ParameterizedTest(name = "tier order holds at multiplier {0}")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void tierOrderIsPreserved(Double multiplier) {
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);

            assertTrue(t3 > t2,
                    "T3 must outrank T2 at multiplier " + multiplier
                            + " (t3=" + t3 + ", t2=" + t2 + ")");
            assertTrue(t2 > t1,
                    "T2 must outrank T1 at multiplier " + multiplier
                            + " (t2=" + t2 + ", t1=" + t1 + ")");
        }

        @Test
        @DisplayName("tier order survives the worst case where T1 is saturated")
        void tierOrderSurvivesSaturatedT1() {
            double t1 = calculator.compute(Tier.T1, Double.MAX_VALUE);
            double t2 = calculator.compute(Tier.T2, 1.0d);
            double t3 = calculator.compute(Tier.T3, 1.0d);

            assertEquals(1.5d, t1, TOLERANCE);
            assertTrue(t3 > t2 && t2 > t1,
                    "a saturated T1 must still rank below an unsaturated T2 and T3");
        }
    }

    @Nested
    @DisplayName("resolution is deterministic")
    class Determinism {

        @ParameterizedTest(name = "repeated resolution at multiplier {0} is bit-identical")
        @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
        void repeatedResolutionIsBitIdentical(double multiplier) {
            for (Tier tier : Tier.values()) {
                double first = calculator.compute(tier, multiplier);
                double second = calculator.compute(tier, multiplier);
                double third = calculator.compute(tier, multiplier);

                assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                        "non-deterministic result for " + tier + " at multiplier " + multiplier);
                assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(third),
                        "non-deterministic result for " + tier + " at multiplier " + multiplier);
            }
        }
    }
}
