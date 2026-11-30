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
 * <p>Purpose: actively attempt to break the tier ceiling contract with inputs the
 * original brief never enumerated (zero, fractional, huge, negative, NaN, null,
 * infinities). A green run here is a failed falsification attempt, not a proof of
 * correctness; every assertion names the exact input that would break it.
 *
 * <p>Determinism: the calculator is stateless and takes no clock, no random source
 * and no generated id, so every case is reproducible bit-for-bit.
 */
class EffectiveWeightCalculatorFalsificationTest {

    /** T1 hard ceiling from the brief: base 1.0, max 1.5. */
    private static final double T1_CEILING = 1.5d;
    /** T2 ceiling from the brief: base 2.5, max 4.0. */
    private static final double T2_CEILING = 4.0d;
    /** T3 ceiling from the brief: base 5.0, max 8.0. */
    private static final double T3_CEILING = 8.0d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The accepted half of the matrix: multipliers that must resolve to a value
     * at or below the tier ceiling.
     */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d);
    }

    /**
     * The rejected half of the matrix: values that must raise a coded validation
     * error instead of being silently coerced.
     */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0d, -0.0001d, -1_000_000.0d, Double.NaN,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY);
    }

    @Nested
    @DisplayName("T1 hard ceiling (base 1.0, max 1.5)")
    class T1Ceiling {

        @ParameterizedTest(name = "multiplier={0} resolves at or below 1.5")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void neverExceedsCeiling(double multiplier) {
            double result = calculator.compute(Tier.T1, multiplier);

            assertTrue(result <= T1_CEILING,
                    "T1 exceeded its hard ceiling for multiplier=" + multiplier
                            + " -> " + result);
            assertTrue(result >= 0.0d,
                    "T1 produced a negative weight for multiplier=" + multiplier
                            + " -> " + result);
        }

        @Test
        @DisplayName("multiplier=1e6 is clamped exactly to 1.5, not merely bounded")
        void hugeMultiplierClampsToCeiling() {
            assertEquals(T1_CEILING, calculator.compute(Tier.T1, 1_000_000.0d), 0.0d,
                    "T1 must clamp to exactly its ceiling under an extreme multiplier");
        }

        @Test
        @DisplayName("multiplier=0 yields exactly zero, not the base weight")
        void zeroMultiplierYieldsZero() {
            assertEquals(0.0d, calculator.compute(Tier.T1, 0.0d), 0.0d,
                    "a zero multiplier must zero the weight, not fall back to base");
        }

        @Test
        @DisplayName("multiplier=1 yields exactly the base weight")
        void unitMultiplierYieldsBase() {
            assertEquals(Tier.T1.baseWeight(), calculator.compute(Tier.T1, 1.0d), 0.0d,
                    "a unit multiplier must return the tier base weight unchanged");
        }

        @ParameterizedTest(name = "rejected multiplier={0} raises a coded error")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#rejectedMultipliers")
        void rejectedMultiplierRaisesCodedError(double multiplier) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T1, multiplier),
                    "multiplier=" + multiplier + " must be rejected, not coerced");

            assertEquals("multiplier", error.field(),
                    "the validation error must name the offending field");
        }

        @Test
        @DisplayName("null multiplier raises a coded error")
        void nullMultiplierRaisesCodedError() {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T1, null),
                    "a null multiplier must be rejected, not defaulted");

            assertEquals("multiplier", error.field(),
                    "the validation error must name the offending field");
        }

        @Test
        @DisplayName("null tier raises a coded error")
        void nullTierRaisesCodedError() {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(null, 1.0d),
                    "a null tier must be rejected, not defaulted");

            assertEquals("tier", error.field(),
                    "the validation error must name the offending field");
        }
    }

    @Nested
    @DisplayName("T2 ceiling (base 2.5, max 4.0)")
    class T2Ceiling {

        @ParameterizedTest(name = "multiplier={0} resolves at or below 4.0")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void neverExceedsCeiling(double multiplier) {
            double result = calculator.compute(Tier.T2, multiplier);

            assertTrue(result <= T2_CEILING,
                    "T2 exceeded its ceiling for multiplier=" + multiplier
                            + " -> " + result);
        }

        @Test
        @DisplayName("multiplier=1e6 is clamped exactly to 4.0")
        void hugeMultiplierClampsToCeiling() {
            assertEquals(T2_CEILING, calculator.compute(Tier.T2, 1_000_000.0d), 0.0d,
                    "T2 must clamp to exactly its ceiling under an extreme multiplier");
        }

        @ParameterizedTest(name = "rejected multiplier={0} raises a coded error")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#rejectedMultipliers")
        void rejectedMultiplierRaisesCodedError(double multiplier) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T2, multiplier),
                    "multiplier=" + multiplier + " must be rejected for T2 as well");

            assertEquals("multiplier", error.field(),
                    "the validation error must name the offending field");
        }

        @Test
        @DisplayName("null multiplier raises a coded error for T2")
        void nullMultiplierRaisesCodedError() {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T2, null),
                    "a null multiplier must be rejected for T2");

            assertEquals("multiplier", error.field(),
                    "the validation error must name the offending field");
        }
    }

    @Nested
    @DisplayName("T3 ceiling (base 5.0, max 8.0)")
    class T3Ceiling {

        @ParameterizedTest(name = "multiplier={0} resolves at or below 8.0")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultipliers")
        void neverExceedsCeiling(double multiplier) {
            double result = calculator.compute(Tier.T3, multiplier);

            assertTrue(result <= T3_CEILING,
                    "T3 exceeded its ceiling for multiplier=" + multiplier
                            + " -> " + result);
        }

        @Test
        @DisplayName("multiplier=1e6 is clamped exactly to 8.0")
        void hugeMultiplierClampsToCeiling() {
            assertEquals(T3_CEILING, calculator.compute(Tier.T3, 1_000_000.0d), 0.0d,
                    "T3 must clamp to exactly its ceiling under an extreme multiplier");
        }

        @ParameterizedTest(name = "rejected multiplier={0} raises a coded error")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#rejectedMultipliers")
        void rejectedMultiplierRaisesCodedError(double multiplier) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T3, multiplier),
                    "multiplier=" + multiplier + " must be rejected for T3 as well");

            assertEquals("multiplier", error.field(),
                    "the validation error must name the offending field");
        }

        @Test
        @DisplayName("null multiplier raises a coded error for T3")
        void nullMultiplierRaisesCodedError() {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T3, null),
                    "a null multiplier must be rejected for T3");

            assertEquals("multiplier", error.field(),
                    "the validation error must name the offending field");
        }
    }

    @Nested
    @DisplayName("Tier ordering is preserved under every accepted multiplier")
    class TierOrdering {

        @ParameterizedTest(name = "multiplier={0} keeps T3 >= T2 >= T1")
        @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
        void orderingHolds(double multiplier) {
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);

            assertTrue(t3 >= t2,
                    "T3 must not fall below T2 for multiplier=" + multiplier
                            + " (t3=" + t3 + ", t2=" + t2 + ")");
            assertTrue(t2 >= t1,
                    "T2 must not fall below T1 for multiplier=" + multiplier
                            + " (t2=" + t2 + ", t1=" + t1 + ")");
        }
    }

    @Nested
    @DisplayName("Determinism")
    class Determinism {

        @ParameterizedTest(name = "multiplier={0} is bit-identical across repeated calls")
        @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
        void repeatedCallsAreBitIdentical(double multiplier) {
            double first = calculator.compute(Tier.T1, multiplier);
            double second = calculator.compute(Tier.T1, multiplier);
            double third = calculator.compute(Tier.T1, multiplier);

            assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                    "repeated resolution must be bit-identical for multiplier=" + multiplier);
            assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(third),
                    "repeated resolution must be bit-identical for multiplier=" + multiplier);
        }
    }
}
