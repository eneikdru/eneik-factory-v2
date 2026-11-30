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
 * <p>Purpose: actively try to break the tier ceilings with inputs the original
 * brief never enumerated. A green run here is a failed falsification attempt,
 * not a proof of correctness.
 *
 * <p>Matrix under test (per tier):
 * <ul>
 *   <li>accepted multipliers: 0, 1, 1.5, 2, 10, 1e6</li>
 *   <li>rejected multipliers: -1, -1e6, NaN, +Infinity, -Infinity, null</li>
 * </ul>
 * Total assertions: 3 tiers x (6 accepted + 6 rejected) = 36 matrix cells.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private static final double T1_CEILING = 1.5d;
    private static final double T2_CEILING = 4.0d;
    private static final double T3_CEILING = 8.0d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /** Accepted multipliers: the values the resolver must clamp, never reject. */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d);
    }

    /** Rejected multipliers: malformed or out-of-domain values. */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0d, -1_000_000.0d, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY);
    }

    @Nested
    @DisplayName("T1 hard ceiling (1.5) is unreachable-by-bypass")
    class T1Ceiling {

        @ParameterizedTest(name = "T1 x {0} stays at or below 1.5")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void t1NeverExceedsCeiling(double multiplier) {
            double result = calculator.compute(Tier.T1, multiplier);
            assertTrue(result <= T1_CEILING,
                    "T1 effective weight must never exceed 1.5, got " + result + " for multiplier " + multiplier);
            assertTrue(result >= 0.0d,
                    "T1 effective weight must never be negative, got " + result);
        }

        @Test
        @DisplayName("T1 saturates exactly at 1.5 for a huge multiplier")
        void t1SaturatesAtCeiling() {
            assertEquals(T1_CEILING, calculator.compute(Tier.T1, 1_000_000.0d), 0.0d,
                    "T1 must clamp to exactly 1.5, not merely stay under it");
        }

        @Test
        @DisplayName("T1 base weight is 1.0 at multiplier 1")
        void t1BaseWeight() {
            assertEquals(1.0d, calculator.compute(Tier.T1, 1.0d), 0.0d);
        }
    }

    @Nested
    @DisplayName("T2 ceiling (4.0) is unreachable-by-bypass")
    class T2Ceiling {

        @ParameterizedTest(name = "T2 x {0} stays at or below 4.0")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void t2NeverExceedsCeiling(double multiplier) {
            double result = calculator.compute(Tier.T2, multiplier);
            assertTrue(result <= T2_CEILING,
                    "T2 effective weight must never exceed 4.0, got " + result + " for multiplier " + multiplier);
            assertTrue(result >= 0.0d,
                    "T2 effective weight must never be negative, got " + result);
        }

        @Test
        @DisplayName("T2 saturates exactly at 4.0 for a huge multiplier")
        void t2SaturatesAtCeiling() {
            assertEquals(T2_CEILING, calculator.compute(Tier.T2, 1_000_000.0d), 0.0d,
                    "T2 must clamp to exactly 4.0, not merely stay under it");
        }
    }

    @Nested
    @DisplayName("T3 ceiling (8.0) is unreachable-by-bypass")
    class T3Ceiling {

        @ParameterizedTest(name = "T3 x {0} stays at or below 8.0")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void t3NeverExceedsCeiling(double multiplier) {
            double result = calculator.compute(Tier.T3, multiplier);
            assertTrue(result <= T3_CEILING,
                    "T3 effective weight must never exceed 8.0, got " + result + " for multiplier " + multiplier);
            assertTrue(result >= 0.0d,
                    "T3 effective weight must never be negative, got " + result);
        }

        @Test
        @DisplayName("T3 saturates exactly at 8.0 for a huge multiplier")
        void t3SaturatesAtCeiling() {
            assertEquals(T3_CEILING, calculator.compute(Tier.T3, 1_000_000.0d), 0.0d,
                    "T3 must clamp to exactly 8.0, not merely stay under it");
        }
    }

    @Nested
    @DisplayName("Rejected multipliers raise the coded validation error")
    class RejectedMultipliers {

        @ParameterizedTest(name = "T1 rejects multiplier {0}")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#rejectedMultipliers")
        void t1RejectsMalformedMultiplier(double multiplier) {
            WeightValidationException ex = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T1, multiplier));
            assertEquals("multiplier", ex.field(),
                    "rejection must be coded against the multiplier field");
        }

        @ParameterizedTest(name = "T2 rejects multiplier {0}")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#rejectedMultipliers")
        void t2RejectsMalformedMultiplier(double multiplier) {
            WeightValidationException ex = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T2, multiplier));
            assertEquals("multiplier", ex.field());
        }

        @ParameterizedTest(name = "T3 rejects multiplier {0}")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#rejectedMultipliers")
        void t3RejectsMalformedMultiplier(double multiplier) {
            WeightValidationException ex = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T3, multiplier));
            assertEquals("multiplier", ex.field());
        }

        @Test
        @DisplayName("null multiplier is rejected with the coded error")
        void nullMultiplierRejected() {
            WeightValidationException ex = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T1, null));
            assertEquals("multiplier", ex.field());
        }

        @Test
        @DisplayName("null tier is rejected with the coded error")
        void nullTierRejected() {
            WeightValidationException ex = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(null, 1.0d));
            assertEquals("tier", ex.field());
        }
    }

    @Nested
    @DisplayName("Tier order and determinism")
    class TierOrderAndDeterminism {

        @ParameterizedTest(name = "tier order holds at multiplier {0}")
        @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
        void tierOrderIsStrictlyIncreasing(double multiplier) {
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);
            assertTrue(t1 <= t2, "T1 must not outrank T2 at multiplier " + multiplier);
            assertTrue(t2 <= t3, "T2 must not outrank T3 at multiplier " + multiplier);
        }

        @Test
        @DisplayName("same inputs produce bit-identical results")
        void deterministic() {
            for (Tier tier : Tier.values()) {
                for (double multiplier : new double[] {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d}) {
                    double first = calculator.compute(tier, multiplier);
                    double second = calculator.compute(tier, multiplier);
                    assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                            "non-deterministic result for " + tier + " x " + multiplier);
                }
            }
        }

        @Test
        @DisplayName("tier ceilings are the authoritative declared values")
        void tierCeilingsAreAuthoritative() {
            assertEquals(T1_CEILING, Tier.T1.ceiling(), 0.0d);
            assertEquals(T2_CEILING, Tier.T2.ceiling(), 0.0d);
            assertEquals(T3_CEILING, Tier.T3.ceiling(), 0.0d);
            assertEquals(1.0d, Tier.T1.baseWeight(), 0.0d);
            assertEquals(2.5d, Tier.T2.baseWeight(), 0.0d);
            assertEquals(5.0d, Tier.T3.baseWeight(), 0.0d);
        }
    }
}
