package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Falsification suite for {@link EffectiveWeightCalculator}.
 *
 * <p>Popper D008: the goal is to actively attack the resolver with extreme and
 * malformed multipliers and prove the tier ceilings hold for inputs the brief
 * never enumerated. A green run here is a failed falsification attempt, not a
 * proof of correctness.</p>
 */
class EffectiveWeightCalculatorFalsificationTest {

    /** Tolerance for double comparison; the calculator is exact but we never
     *  rely on bit-identical equality across a serialization boundary. */
    private static final double EPSILON = 1e-9d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /** The accepted (finite, non-negative) multiplier matrix. */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d);
    }

    /** The rejected multiplier matrix: negative, NaN, null. */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0d, -0.0001d, -1_000_000.0d, Double.NaN, null);
    }

    @ParameterizedTest(name = "T1 ceiling holds for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 never exceeds its hard ceiling of 1.5 under any accepted multiplier")
    void t1NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);
        assertTrue(result <= Tier.T1.ceiling() + EPSILON,
                "T1 result " + result + " exceeded ceiling 1.5 for multiplier " + multiplier);
        assertTrue(result >= 0.0d, "T1 result must never be negative");
    }

    @ParameterizedTest(name = "T2 ceiling holds for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 never exceeds its ceiling of 4.0 under any accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);
        assertTrue(result <= Tier.T2.ceiling() + EPSILON,
                "T2 result " + result + " exceeded ceiling 4.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 ceiling holds for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 never exceeds its ceiling of 8.0 under any accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);
        assertTrue(result <= Tier.T3.ceiling() + EPSILON,
                "T3 result " + result + " exceeded ceiling 8.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T1 rejects multiplier={0}")
    @MethodSource("rejectedMultipliers")
    @DisplayName("T1 rejects negative, NaN and null multipliers with a coded validation error")
    void t1RejectsInvalidMultiplier(Double multiplier) {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier));
        assertEquals("multiplier", ex.field(), "validation error must name the multiplier field");
    }

    @ParameterizedTest(name = "T2 rejects multiplier={0}")
    @MethodSource("rejectedMultipliers")
    @DisplayName("T2 rejects negative, NaN and null multipliers with a coded validation error")
    void t2RejectsInvalidMultiplier(Double multiplier) {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T2, multiplier));
        assertEquals("multiplier", ex.field());
    }

    @ParameterizedTest(name = "T3 rejects multiplier={0}")
    @MethodSource("rejectedMultipliers")
    @DisplayName("T3 rejects negative, NaN and null multipliers with a coded validation error")
    void t3RejectsInvalidMultiplier(Double multiplier) {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T3, multiplier));
        assertEquals("multiplier", ex.field());
    }

    @ParameterizedTest(name = "infinite multiplier={0} is rejected")
    @ValueSource(doubles = {Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY})
    @DisplayName("Infinite multipliers are rejected rather than clamped")
    void infiniteMultiplierIsRejected(double multiplier) {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier));
        assertEquals("multiplier", ex.field());
    }

    @Test
    @DisplayName("A null tier is rejected with a coded validation error")
    void nullTierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", ex.field());
    }

    @Test
    @DisplayName("Tier order is strict: T3 base > T2 base > T1 base and ceilings are ordered")
    void tierOrderIsStrict() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight(), "T3 base must outrank T2");
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight(), "T2 base must outrank T1");
        assertTrue(Tier.T3.ceiling() > Tier.T2.ceiling(), "T3 ceiling must outrank T2");
        assertTrue(Tier.T2.ceiling() > Tier.T1.ceiling(), "T2 ceiling must outrank T1");
        assertEquals(1.5d, Tier.T1.ceiling(), EPSILON, "T1 hard ceiling is 1.5");
        assertEquals(4.0d, Tier.T2.ceiling(), EPSILON, "T2 ceiling is 4.0");
        assertEquals(8.0d, Tier.T3.ceiling(), EPSILON, "T3 ceiling is 8.0");
    }

    @Test
    @DisplayName("The tested matrix is non-trivial: at least 6 accepted and 5 rejected values")
    void testedMatrixSizeIsReported() {
        long accepted = acceptedMultipliers().count();
        long rejected = rejectedMultipliers().count();
        assertTrue(accepted >= 6, "accepted matrix must cover at least 6 multipliers, was " + accepted);
        assertTrue(rejected >= 5, "rejected matrix must cover at least 5 multipliers, was " + rejected);
    }

    @Test
    @DisplayName("The same inputs always produce a bit-identical result")
    void computationIsDeterministic() {
        double first = calculator.compute(Tier.T3, 1.7d);
        double second = calculator.compute(Tier.T3, 1.7d);
        assertEquals(first, second, 0.0d, "repeated computation must be bit-identical");
    }
}
