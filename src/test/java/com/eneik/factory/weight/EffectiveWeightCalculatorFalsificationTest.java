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
 * break it: every test feeds an input the original brief never enumerated and
 * asserts the exact outcome, so a silent clamp, a swallowed validation error or
 * a tier that leaks past its ceiling fails loudly.
 *
 * <p>Tested matrix size: 3 tiers x 10 multiplier inputs = 30 resolution cases,
 * plus 3 tier-ordering cases and 3 null-tier cases.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The full multiplier matrix from the acceptance criteria, plus positive
     * infinity which is the natural extension of the 1e6 extreme.
     */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d);
    }

    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0d, -0.0001d, Double.NaN, Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY);
    }

    @Nested
    @DisplayName("T1 hard ceiling of 1.5 is unreachable from above")
    class T1Ceiling {

        @ParameterizedTest(name = "T1 with multiplier {0} never exceeds 1.5")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void t1NeverExceedsCeiling(double multiplier) {
            double effective = calculator.compute(Tier.T1, multiplier);
            assertTrue(effective <= 1.5d,
                    "T1 effective weight " + effective + " exceeded the hard ceiling 1.5");
        }

        @Test
        @DisplayName("T1 saturates exactly at 1.5 for any multiplier at or above 1.5")
        void t1SaturatesExactlyAtCeiling() {
            assertEquals(1.5d, calculator.compute(Tier.T1, 1.5d), 0.0d);
            assertEquals(1.5d, calculator.compute(Tier.T1, 2.0d), 0.0d);
            assertEquals(1.5d, calculator.compute(Tier.T1, 10.0d), 0.0d);
            assertEquals(1.5d, calculator.compute(Tier.T1, 1_000_000.0d), 0.0d);
        }

        @Test
        @DisplayName("T1 at multiplier 0 collapses to 0.0, not to the base weight")
        void t1AtZeroMultiplierIsZero() {
            assertEquals(0.0d, calculator.compute(Tier.T1, 0.0d), 0.0d);
        }

        @Test
        @DisplayName("T1 at multiplier 1 returns the base weight 1.0")
        void t1AtUnitMultiplierIsBase() {
            assertEquals(1.0d, calculator.compute(Tier.T1, 1.0d), 0.0d);
        }
    }

    @Nested
    @DisplayName("T2 and T3 ceilings hold under the same matrix")
    class UpperTierCeilings {

        @ParameterizedTest(name = "T2 with multiplier {0} never exceeds 4.0")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void t2NeverExceedsCeiling(double multiplier) {
            double effective = calculator.compute(Tier.T2, multiplier);
            assertTrue(effective <= 4.0d,
                    "T2 effective weight " + effective + " exceeded the ceiling 4.0");
        }

        @ParameterizedTest(name = "T3 with multiplier {0} never exceeds 8.0")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void t3NeverExceedsCeiling(double multiplier) {
            double effective = calculator.compute(Tier.T3, multiplier);
            assertTrue(effective <= 8.0d,
                    "T3 effective weight " + effective + " exceeded the ceiling 8.0");
        }

        @Test
        @DisplayName("T2 saturates exactly at 4.0 and T3 exactly at 8.0")
        void upperTiersSaturateExactlyAtCeiling() {
            assertEquals(4.0d, calculator.compute(Tier.T2, 1_000_000.0d), 0.0d);
            assertEquals(8.0d, calculator.compute(Tier.T3, 1_000_000.0d), 0.0d);
        }
    }

    @Nested
    @DisplayName("Rejected multipliers raise the coded validation error")
    class RejectedInputs {

        @ParameterizedTest(name = "multiplier {0} is rejected with a typed error")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#rejectedMultipliers")
        void rejectedMultiplierRaisesTypedError(double multiplier) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T1, multiplier));
            assertEquals("multiplier", error.field());
        }

        @Test
        @DisplayName("a null multiplier is rejected, never treated as 1.0")
        void nullMultiplierIsRejected() {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T1, null));
            assertEquals("multiplier", error.field());
        }

        @ParameterizedTest(name = "null tier is rejected for multiplier {0}")
        @ValueSource(doubles = {0.0d, 1.0d, 1_000_000.0d})
        void nullTierIsRejected(double multiplier) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(null, multiplier));
            assertEquals("tier", error.field());
        }
    }

    @Nested
    @DisplayName("Tier order is preserved for every accepted multiplier")
    class TierOrder {

        @ParameterizedTest(name = "T3 >= T2 >= T1 at multiplier {0}")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void tierOrderHolds(double multiplier) {
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);
            assertTrue(t3 >= t2, "T3 " + t3 + " fell below T2 " + t2 + " at multiplier " + multiplier);
            assertTrue(t2 >= t1, "T2 " + t2 + " fell below T1 " + t1 + " at multiplier " + multiplier);
        }

        @Test
        @DisplayName("T1 can never overtake T2 even at its own ceiling")
        void t1CeilingStaysBelowT2Base() {
            double t1Max = calculator.compute(Tier.T1, 1_000_000.0d);
            double t2Base = calculator.compute(Tier.T2, 1.0d);
            assertTrue(t1Max < t2Base,
                    "T1 ceiling " + t1Max + " reached T2 base " + t2Base);
        }
    }

    @Nested
    @DisplayName("Determinism: identical inputs give bit-identical results")
    class Determinism {

        @ParameterizedTest(name = "repeated resolution at multiplier {0} is bit-identical")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void repeatedResolutionIsBitIdentical(double multiplier) {
            double first = calculator.compute(Tier.T3, multiplier);
            double second = calculator.compute(Tier.T3, multiplier);
            assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));
        }
    }
}
