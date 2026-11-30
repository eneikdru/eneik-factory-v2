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
 * <p>Epistemic stance (BARCAN-TAG-06, Popper): a passing run is not proof of
 * correctness, it is a failed attempt at falsification. This suite therefore
 * attacks the calculator with multipliers the original brief never enumerated
 * (0, 1.5, 1e6, negative, NaN, null, +/-Infinity) and asserts the two
 * invariants that must survive every attack:
 *
 * <ol>
 *   <li>no accepted result ever exceeds the tier ceiling
 *       (T1 = 1.5, T2 = 4.0, T3 = 8.0);</li>
 *   <li>every rejected value produces the coded
 *       {@link WeightValidationException} naming the offending field.</li>
 * </ol>
 *
 * <p>All assertions are deterministic: no randomness, no clock, no JSON
 * boundary. Doubles are compared with exact equality against the documented
 * clamp semantics ({@code min(base * multiplier, ceiling)}), which is
 * bit-reproducible for the fixed literals used here.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /** The full adversarial multiplier matrix from the acceptance criteria. */
    static Stream<Double> acceptedMultiplierMatrix() {
        return Stream.of(
                0.0d,
                1.0d,
                1.5d,
                2.0d,
                10.0d,
                1_000_000.0d,
                Double.MIN_VALUE,
                Double.MAX_VALUE);
    }

    /** Values that must be rejected with a coded validation error. */
    static Stream<Double> rejectedMultiplierMatrix() {
        return Stream.of(
                -1.0d,
                -0.0001d,
                -1_000_000.0d,
                Double.NaN,
                Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY);
    }

    @Nested
    @DisplayName("T1 hard ceiling (base=1.0, ceiling=1.5) is never breached")
    class T1Ceiling {

        @ParameterizedTest(name = "multiplier={0} -> result <= 1.5")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultiplierMatrix")
        void t1NeverExceedsCeiling(double multiplier) {
            double result = calculator.compute(Tier.T1, multiplier);
            assertTrue(result <= Tier.T1.ceiling(),
                    "T1 result " + result + " exceeded ceiling " + Tier.T1.ceiling()
                            + " for multiplier " + multiplier);
            assertTrue(result >= 0.0d, "T1 result must never be negative, got " + result);
        }

        @Test
        @DisplayName("T1 at multiplier 1e6 clamps exactly to 1.5")
        void t1AtHugeMultiplierClampsExactly() {
            assertEquals(1.5d, calculator.compute(Tier.T1, 1_000_000.0d), 0.0d);
        }

        @Test
        @DisplayName("T1 at multiplier 2 clamps exactly to 1.5")
        void t1AtMultiplierTwoClampsExactly() {
            assertEquals(1.5d, calculator.compute(Tier.T1, 2.0d), 0.0d);
        }

        @Test
        @DisplayName("T1 at multiplier 1.5 is exactly the ceiling")
        void t1AtMultiplierOnePointFiveIsCeiling() {
            assertEquals(1.5d, calculator.compute(Tier.T1, 1.5d), 0.0d);
        }

        @Test
        @DisplayName("T1 at multiplier 0 is exactly 0")
        void t1AtZeroIsZero() {
            assertEquals(0.0d, calculator.compute(Tier.T1, 0.0d), 0.0d);
        }

        @Test
        @DisplayName("T1 at multiplier 1 is exactly the base weight")
        void t1AtOneIsBase() {
            assertEquals(Tier.T1.baseWeight(), calculator.compute(Tier.T1, 1.0d), 0.0d);
        }
    }

    @Nested
    @DisplayName("T2 ceiling (base=2.5, ceiling=4.0) is never breached")
    class T2Ceiling {

        @ParameterizedTest(name = "multiplier={0} -> result <= 4.0")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultiplierMatrix")
        void t2NeverExceedsCeiling(double multiplier) {
            double result = calculator.compute(Tier.T2, multiplier);
            assertTrue(result <= Tier.T2.ceiling(),
                    "T2 result " + result + " exceeded ceiling " + Tier.T2.ceiling()
                            + " for multiplier " + multiplier);
        }

        @Test
        @DisplayName("T2 at multiplier 1e6 clamps exactly to 4.0")
        void t2AtHugeMultiplierClampsExactly() {
            assertEquals(4.0d, calculator.compute(Tier.T2, 1_000_000.0d), 0.0d);
        }

        @Test
        @DisplayName("T2 at multiplier 2 clamps exactly to 4.0")
        void t2AtMultiplierTwoClampsExactly() {
            assertEquals(4.0d, calculator.compute(Tier.T2, 2.0d), 0.0d);
        }
    }

    @Nested
    @DisplayName("T3 ceiling (base=5.0, ceiling=8.0) is never breached")
    class T3Ceiling {

        @ParameterizedTest(name = "multiplier={0} -> result <= 8.0")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultiplierMatrix")
        void t3NeverExceedsCeiling(double multiplier) {
            double result = calculator.compute(Tier.T3, multiplier);
            assertTrue(result <= Tier.T3.ceiling(),
                    "T3 result " + result + " exceeded ceiling " + Tier.T3.ceiling()
                            + " for multiplier " + multiplier);
        }

        @Test
        @DisplayName("T3 at multiplier 1e6 clamps exactly to 8.0")
        void t3AtHugeMultiplierClampsExactly() {
            assertEquals(8.0d, calculator.compute(Tier.T3, 1_000_000.0d), 0.0d);
        }

        @Test
        @DisplayName("T3 at multiplier 2 clamps exactly to 8.0")
        void t3AtMultiplierTwoClampsExactly() {
            assertEquals(8.0d, calculator.compute(Tier.T3, 2.0d), 0.0d);
        }
    }

    @Nested
    @DisplayName("Tier order T3 >> T2 >> T1 survives the matrix")
    class TierOrder {

        @ParameterizedTest(name = "multiplier={0} -> T3 >= T2 >= T1")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultiplierMatrix")
        void tierOrderIsMonotonic(double multiplier) {
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);
            assertTrue(t3 >= t2, "T3 (" + t3 + ") must be >= T2 (" + t2 + ") at multiplier " + multiplier);
            assertTrue(t2 >= t1, "T2 (" + t2 + ") must be >= T1 (" + t1 + ") at multiplier " + multiplier);
        }
    }

    @Nested
    @DisplayName("Rejected multipliers raise the coded validation error")
    class RejectedMultipliers {

        @ParameterizedTest(name = "multiplier={0} -> WeightValidationException")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#rejectedMultiplierMatrix")
        void rejectedMultiplierThrows(double multiplier) {
            WeightValidationException ex = assertThrows(
                    WeightValidationException.class,
                    () -> calculator.compute(Tier.T1, multiplier),
                    "multiplier " + multiplier + " must be rejected");
            assertEquals("multiplier", ex.field(),
                    "rejection must name the multiplier field, got: " + ex.field());
        }

        @Test
        @DisplayName("null multiplier is rejected")
        void nullMultiplierIsRejected() {
            WeightValidationException ex = assertThrows(
                    WeightValidationException.class,
                    () -> calculator.compute(Tier.T1, null));
            assertEquals("multiplier", ex.field());
        }

        @Test
        @DisplayName("null tier is rejected")
        void nullTierIsRejected() {
            WeightValidationException ex = assertThrows(
                    WeightValidationException.class,
                    () -> calculator.compute(null, 1.0d));
            assertEquals("tier", ex.field());
        }

        @ParameterizedTest(name = "tier={0} rejects negative multiplier")
        @ValueSource(strings = {"T1", "T2", "T3"})
        void everyTierRejectsNegativeMultiplier(String tierName) {
            Tier tier = Tier.valueOf(tierName);
            assertThrows(WeightValidationException.class, () -> calculator.compute(tier, -1.0d));
        }
    }

    @Nested
    @DisplayName("Determinism: identical inputs produce bit-identical results")
    class Determinism {

        @ParameterizedTest(name = "multiplier={0} is reproducible")
        @MethodSource("com.eneik.factory.weight.EffectiveWeightCalculatorFalsificationTest#acceptedMultiplierMatrix")
        void repeatedCallsAreBitIdentical(double multiplier) {
            double first = calculator.compute(Tier.T2, multiplier);
            double second = calculator.compute(Tier.T2, multiplier);
            assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                    "non-deterministic result for multiplier " + multiplier);
        }
    }
}
