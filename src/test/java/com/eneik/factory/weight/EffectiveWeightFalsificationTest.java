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
 * <p>Purpose: actively try to break the tier ceilings with multipliers the
 * brief never enumerated. A green run here is a failed attempt at
 * falsification, not a proof of correctness; the matrix is deliberately
 * hostile (zero, fractional, huge, negative, NaN, null).
 *
 * <p>Every accepted result must be at most the tier ceiling; every rejected
 * value must surface the typed {@link WeightValidationException} with the
 * offending field named.
 */
class EffectiveWeightFalsificationTest {

    private static final double T1_CEILING = 1.5d;
    private static final double T2_CEILING = 4.0d;
    private static final double T3_CEILING = 8.0d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /** Accepted multipliers: finite and non-negative. */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d, Double.MAX_VALUE);
    }

    /** Rejected multipliers: negative, NaN, infinite, null. */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-0.0001d, -1.0d, -1_000_000.0d, Double.NaN,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, null);
    }

    @ParameterizedTest(name = "T1 with multiplier {0} never exceeds 1.5")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 hard ceiling holds for every accepted multiplier")
    void t1NeverExceedsCeiling(double multiplier) {
        double effective = calculator.compute(Tier.T1, multiplier);
        assertTrue(effective <= T1_CEILING,
                "T1 effective weight " + effective + " exceeded ceiling 1.5 for multiplier " + multiplier);
        assertTrue(effective >= 0.0d, "effective weight must never be negative");
    }

    @ParameterizedTest(name = "T2 with multiplier {0} never exceeds 4.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 ceiling holds for every accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double effective = calculator.compute(Tier.T2, multiplier);
        assertTrue(effective <= T2_CEILING,
                "T2 effective weight " + effective + " exceeded ceiling 4.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 with multiplier {0} never exceeds 8.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 ceiling holds for every accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double effective = calculator.compute(Tier.T3, multiplier);
        assertTrue(effective <= T3_CEILING,
                "T3 effective weight " + effective + " exceeded ceiling 8.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "rejected multiplier {0} raises a typed error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("Malformed multipliers are rejected, never silently clamped")
    void malformedMultiplierIsRejected(Double multiplier) {
        WeightValidationException failure = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier),
                "multiplier " + multiplier + " must be rejected, not clamped");
        assertEquals("multiplier", failure.field(),
                "the validation error must name the offending field");
    }

    @Test
    @DisplayName("A null tier is rejected with a typed error")
    void nullTierIsRejected() {
        WeightValidationException failure = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", failure.field());
    }

    @Test
    @DisplayName("Tier order T3 > T2 > T1 holds at the same multiplier")
    void tierOrderIsPreserved() {
        double multiplier = 1.0d;
        double t1 = calculator.compute(Tier.T1, multiplier);
        double t2 = calculator.compute(Tier.T2, multiplier);
        double t3 = calculator.compute(Tier.T3, multiplier);
        assertTrue(t3 > t2, "T3 must outrank T2 at multiplier " + multiplier);
        assertTrue(t2 > t1, "T2 must outrank T1 at multiplier " + multiplier);
    }

    @Test
    @DisplayName("Ceiling is reached and then held for a huge multiplier")
    void ceilingIsSaturatedNotExceeded() {
        assertEquals(T1_CEILING, calculator.compute(Tier.T1, 1_000_000.0d), 0.0d,
                "T1 must saturate exactly at its ceiling");
        assertEquals(T2_CEILING, calculator.compute(Tier.T2, 1_000_000.0d), 0.0d,
                "T2 must saturate exactly at its ceiling");
        assertEquals(T3_CEILING, calculator.compute(Tier.T3, 1_000_000.0d), 0.0d,
                "T3 must saturate exactly at its ceiling");
    }

    @Test
    @DisplayName("Zero multiplier yields zero, not a negative or NaN value")
    void zeroMultiplierYieldsZero() {
        assertEquals(0.0d, calculator.compute(Tier.T1, 0.0d), 0.0d);
        assertEquals(0.0d, calculator.compute(Tier.T2, 0.0d), 0.0d);
        assertEquals(0.0d, calculator.compute(Tier.T3, 0.0d), 0.0d);
    }

    @ParameterizedTest(name = "determinism for multiplier {0}")
    @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
    @DisplayName("Repeated resolution is bit-identical")
    void resolutionIsDeterministic(double multiplier) {
        double first = calculator.compute(Tier.T1, multiplier);
        double second = calculator.compute(Tier.T1, multiplier);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                "the same inputs must produce a bit-identical result");
    }
}
