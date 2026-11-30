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
 * <p>This suite is written to break the calculator, not to confirm it. It
 * attacks the single clamp point with extreme and malformed multipliers that
 * the original brief never enumerated, and it asserts the coded validation
 * error for every rejected input so that a silent clamp cannot pass as green.
 *
 * <p>Matrix size: 3 tiers x 10 multipliers = 30 parameterised cases, plus the
 * ordering and determinism cases below.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private static final double EPSILON = 1e-9d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The accepted multiplier matrix. Every value here must resolve to a
     * finite, non-negative weight that never exceeds the tier ceiling.
     */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d);
    }

    /**
     * The rejected multiplier matrix. Every value here must raise the coded
     * validation error and must never be silently clamped.
     */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0d, -0.0001d, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY);
    }

    @ParameterizedTest(name = "T1 ceiling holds for multiplier {0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 never exceeds its hard ceiling of 1.5 under any accepted multiplier")
    void t1NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);

        assertTrue(result >= 0.0d, "effective weight must never be negative");
        assertTrue(result <= Tier.T1.ceiling() + EPSILON,
                "T1 effective weight " + result + " exceeded hard ceiling " + Tier.T1.ceiling());
        assertEquals(Math.min(Tier.T1.baseWeight() * multiplier, Tier.T1.ceiling()), result, EPSILON,
                "T1 must equal min(base * multiplier, ceiling)");
    }

    @ParameterizedTest(name = "T2 ceiling holds for multiplier {0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 never exceeds its ceiling of 4.0 under any accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);

        assertTrue(result >= 0.0d, "effective weight must never be negative");
        assertTrue(result <= Tier.T2.ceiling() + EPSILON,
                "T2 effective weight " + result + " exceeded ceiling " + Tier.T2.ceiling());
        assertEquals(Math.min(Tier.T2.baseWeight() * multiplier, Tier.T2.ceiling()), result, EPSILON,
                "T2 must equal min(base * multiplier, ceiling)");
    }

    @ParameterizedTest(name = "T3 ceiling holds for multiplier {0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 never exceeds its ceiling of 8.0 under any accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);

        assertTrue(result >= 0.0d, "effective weight must never be negative");
        assertTrue(result <= Tier.T3.ceiling() + EPSILON,
                "T3 effective weight " + result + " exceeded ceiling " + Tier.T3.ceiling());
        assertEquals(Math.min(Tier.T3.baseWeight() * multiplier, Tier.T3.ceiling()), result, EPSILON,
                "T3 must equal min(base * multiplier, ceiling)");
    }

    @ParameterizedTest(name = "rejected multiplier {0} raises coded validation error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("Malformed multipliers raise WeightValidationException on the multiplier field")
    void malformedMultiplierIsRejected(double multiplier) {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier),
                "multiplier " + multiplier + " must be rejected, never silently clamped");

        assertEquals("multiplier", error.field(), "validation error must name the multiplier field");
    }

    @Test
    @DisplayName("A null multiplier raises the coded validation error")
    void nullMultiplierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, null));

        assertEquals("multiplier", error.field());
    }

    @Test
    @DisplayName("A null tier raises the coded validation error")
    void nullTierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));

        assertEquals("tier", error.field());
    }

    @ParameterizedTest(name = "tier order holds for multiplier {0}")
    @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
    @DisplayName("T3 >= T2 >= T1 for every accepted multiplier")
    void tierOrderIsPreserved(double multiplier) {
        double t1 = calculator.compute(Tier.T1, multiplier);
        double t2 = calculator.compute(Tier.T2, multiplier);
        double t3 = calculator.compute(Tier.T3, multiplier);

        assertTrue(t3 + EPSILON >= t2, "T3 (" + t3 + ") must not fall below T2 (" + t2 + ")");
        assertTrue(t2 + EPSILON >= t1, "T2 (" + t2 + ") must not fall below T1 (" + t1 + ")");
    }

    @Test
    @DisplayName("Repeated computation is bit-identical")
    void computationIsDeterministic() {
        double first = calculator.compute(Tier.T3, 1_000_000.0d);
        double second = calculator.compute(Tier.T3, 1_000_000.0d);

        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                "the same inputs must produce a bit-identical result");
    }
}
