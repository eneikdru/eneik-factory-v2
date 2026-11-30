package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Falsification suite for {@link EffectiveWeightCalculator}.
 *
 * <p>Popper (BARCAN-TAG-06): the goal is to actively break the ceiling, not to
 * confirm the happy path. Every accepted multiplier must yield a result at or
 * below the tier ceiling; every malformed multiplier must raise the typed
 * validation error rather than being silently clamped.</p>
 *
 * <p>Deterministic by construction: no random source, no clock, no generated
 * ids. Floating-point results are compared with an explicit tolerance.</p>
 */
class EffectiveWeightFalsificationTest {

    private static final double EPSILON = 1e-9d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /** Accepted multipliers: finite and non-negative. */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d);
    }

    /** Malformed multipliers: negative, NaN, infinite, null. */
    static Stream<Arguments> rejectedMultipliers() {
        return Stream.of(
                Arguments.of(-1.0d),
                Arguments.of(-0.0001d),
                Arguments.of(Double.NaN),
                Arguments.of(Double.POSITIVE_INFINITY),
                Arguments.of(Double.NEGATIVE_INFINITY),
                Arguments.of((Double) null));
    }

    @ParameterizedTest(name = "T1 with multiplier {0} never exceeds 1.5")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 hard ceiling holds for every accepted multiplier")
    void t1NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);
        assertTrue(result <= Tier.T1.ceiling() + EPSILON,
                "T1 result " + result + " exceeded ceiling 1.5 for multiplier " + multiplier);
        assertEquals(Math.min(Tier.T1.baseWeight() * multiplier, Tier.T1.ceiling()), result, EPSILON);
    }

    @ParameterizedTest(name = "T2 with multiplier {0} never exceeds 4.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 ceiling holds for every accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);
        assertTrue(result <= Tier.T2.ceiling() + EPSILON,
                "T2 result " + result + " exceeded ceiling 4.0 for multiplier " + multiplier);
        assertEquals(Math.min(Tier.T2.baseWeight() * multiplier, Tier.T2.ceiling()), result, EPSILON);
    }

    @ParameterizedTest(name = "T3 with multiplier {0} never exceeds 8.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 ceiling holds for every accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);
        assertTrue(result <= Tier.T3.ceiling() + EPSILON,
                "T3 result " + result + " exceeded ceiling 8.0 for multiplier " + multiplier);
        assertEquals(Math.min(Tier.T3.baseWeight() * multiplier, Tier.T3.ceiling()), result, EPSILON);
    }

    @ParameterizedTest(name = "rejected multiplier {0} raises typed validation error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("Malformed multipliers are rejected, never clamped")
    void malformedMultiplierIsRejected(Double multiplier) {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier));
        assertEquals("multiplier", ex.field());
    }

    @Test
    @DisplayName("Null tier is rejected with a typed validation error")
    void nullTierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", ex.field());
    }

    @ParameterizedTest(name = "tier order T3 > T2 > T1 at multiplier {0}")
    @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
    @DisplayName("Tier order is preserved for every accepted multiplier")
    void tierOrderIsPreserved(double multiplier) {
        double t1 = calculator.compute(Tier.T1, multiplier);
        double t2 = calculator.compute(Tier.T2, multiplier);
        double t3 = calculator.compute(Tier.T3, multiplier);
        assertTrue(t3 >= t2 - EPSILON, "T3 " + t3 + " must be >= T2 " + t2);
        assertTrue(t2 >= t1 - EPSILON, "T2 " + t2 + " must be >= T1 " + t1);
    }

    @Test
    @DisplayName("Same inputs produce bit-identical results")
    void deterministicForSameInputs() {
        double first = calculator.compute(Tier.T3, 1.7d);
        double second = calculator.compute(Tier.T3, 1.7d);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));
    }
}
