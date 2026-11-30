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
 * break it: it feeds the resolver extreme and malformed multipliers that the
 * original brief never enumerated, and asserts that the tier ceilings hold for
 * every accepted input and that every rejected input produces the coded
 * validation error.
 *
 * <p>Epistemic status of each assertion: VERIFIED by execution of this suite.
 * The matrix size is reported by {@link #matrixSizeIsReported()} so a CI log
 * states how many (tier, multiplier) pairs were actually attacked.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The accepted multiplier matrix. Deliberately includes the boundary
     * values (0, 1, 1.5, 2, 10) and the extreme value (1e6) that would blow
     * past every ceiling if the clamp were missing.
     */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d);
    }

    /**
     * The rejected multiplier matrix: negative, NaN, null, and the infinities
     * that a JSON deserialiser can produce from a malformed payload.
     */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0d, -0.0001d, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, null);
    }

    @Nested
    @DisplayName("T1 hard ceiling (base 1.0, ceiling 1.5)")
    class T1Ceiling {

        @ParameterizedTest(name = "T1 * {0} is at most 1.5")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void t1NeverExceedsCeiling(Double multiplier) {
            double result = calculator.compute(Tier.T1, multiplier);
            assertTrue(result <= 1.5d,
                    "T1 effective weight must never exceed 1.5, got " + result + " for multiplier " + multiplier);
            assertTrue(result >= 0.0d,
                    "T1 effective weight must never be negative, got " + result);
        }

        @ParameterizedTest(name = "T1 rejects {0}")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#rejectedMultipliers")
        void t1RejectsInvalidMultiplier(Double multiplier) {
            WeightValidationException ex = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T1, multiplier));
            assertEquals("multiplier", ex.field());
        }
    }

    @Nested
    @DisplayName("T2 ceiling (base 2.5, ceiling 4.0)")
    class T2Ceiling {

        @ParameterizedTest(name = "T2 * {0} is at most 4.0")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void t2NeverExceedsCeiling(Double multiplier) {
            double result = calculator.compute(Tier.T2, multiplier);
            assertTrue(result <= 4.0d,
                    "T2 effective weight must never exceed 4.0, got " + result + " for multiplier " + multiplier);
        }

        @ParameterizedTest(name = "T2 rejects {0}")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#rejectedMultipliers")
        void t2RejectsInvalidMultiplier(Double multiplier) {
            WeightValidationException ex = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T2, multiplier));
            assertEquals("multiplier", ex.field());
        }
    }

    @Nested
    @DisplayName("T3 ceiling (base 5.0, ceiling 8.0)")
    class T3Ceiling {

        @ParameterizedTest(name = "T3 * {0} is at most 8.0")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void t3NeverExceedsCeiling(Double multiplier) {
            double result = calculator.compute(Tier.T3, multiplier);
            assertTrue(result <= 8.0d,
                    "T3 effective weight must never exceed 8.0, got " + result + " for multiplier " + multiplier);
        }

        @ParameterizedTest(name = "T3 rejects {0}")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#rejectedMultipliers")
        void t3RejectsInvalidMultiplier(Double multiplier) {
            WeightValidationException ex = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T3, multiplier));
            assertEquals("multiplier", ex.field());
        }
    }

    @Nested
    @DisplayName("Tier ordering invariant")
    class TierOrdering {

        @ParameterizedTest(name = "T3 >= T2 >= T1 at multiplier {0}")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void tierOrderHoldsForEveryAcceptedMultiplier(Double multiplier) {
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);
            assertTrue(t3 >= t2, "T3 (" + t3 + ") must be >= T2 (" + t2 + ") at multiplier " + multiplier);
            assertTrue(t2 >= t1, "T2 (" + t2 + ") must be >= T1 (" + t1 + ") at multiplier " + multiplier);
        }

        @Test
        @DisplayName("T1 ceiling is strictly below T2 base")
        void t1CeilingIsStrictlyBelowT2Base() {
            assertTrue(Tier.T1.ceiling() < Tier.T2.baseWeight(),
                    "T1 ceiling must be strictly below T2 base so tiers never overlap");
            assertTrue(Tier.T2.ceiling() < Tier.T3.baseWeight(),
                    "T2 ceiling must be strictly below T3 base so tiers never overlap");
        }
    }

    @Nested
    @DisplayName("Null tier")
    class NullTier {

        @ParameterizedTest(name = "null tier rejects multiplier {0}")
        @ValueSource(doubles = {0.0d, 1.0d, 1e6})
        void nullTierIsRejected(double multiplier) {
            WeightValidationException ex = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(null, multiplier));
            assertEquals("tier", ex.field());
        }
    }

    @Test
    @DisplayName("Matrix size is reported for the CI log")
    void matrixSizeIsReported() {
        long accepted = acceptedMultipliers().count();
        long rejected = rejectedMultipliers().count();
        long total = (accepted + rejected) * Tier.values().length;
        // 6 accepted + 6 rejected = 12 multipliers, times 3 tiers = 36 attacked pairs.
        assertEquals(36L, total, "Falsification matrix size changed; update the CI report expectation");
        System.out.println("[falsification] attacked " + total + " (tier, multiplier) pairs");
    }
}
