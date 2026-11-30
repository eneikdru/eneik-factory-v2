package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Falsification suite for the effective-weight resolver.
 *
 * <p>This suite deliberately attacks the resolver with extreme and malformed
 * multipliers rather than confirming the happy path. The matrix is the one
 * named in the acceptance criteria: 0, 1, 1.5, 2, 10, 1e6, negative, NaN, null.
 * Every accepted value must stay at or below the tier ceiling; every rejected
 * value must raise the coded {@link WeightValidationException} naming the
 * offending field.</p>
 */
class EffectiveWeightCalculatorFalsificationTest {

    private static final double TOLERANCE = 1.0e-9d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /** Accepted multipliers: finite and non-negative. */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1.0e6d);
    }

    /** Rejected multipliers: negative, NaN, null. */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0d, -1.0e6d, Double.NaN, null);
    }

    @ParameterizedTest(name = "T1 with multiplier {0} never exceeds 1.5")
    @MethodSource("acceptedMultipliers")
    void t1NeverExceedsHardCeiling(Double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);
        assertTrue(result <= Tier.T1.ceiling() + TOLERANCE,
                "T1 result " + result + " exceeded hard ceiling 1.5 for multiplier " + multiplier);
        assertEquals(Math.min(Tier.T1.baseWeight() * multiplier, Tier.T1.ceiling()), result, TOLERANCE);
    }

    @ParameterizedTest(name = "T2 with multiplier {0} never exceeds 4.0")
    @MethodSource("acceptedMultipliers")
    void t2NeverExceedsItsCeiling(Double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);
        assertTrue(result <= Tier.T2.ceiling() + TOLERANCE,
                "T2 result " + result + " exceeded ceiling 4.0 for multiplier " + multiplier);
        assertEquals(Math.min(Tier.T2.baseWeight() * multiplier, Tier.T2.ceiling()), result, TOLERANCE);
    }

    @ParameterizedTest(name = "T3 with multiplier {0} never exceeds 8.0")
    @MethodSource("acceptedMultipliers")
    void t3NeverExceedsItsCeiling(Double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);
        assertTrue(result <= Tier.T3.ceiling() + TOLERANCE,
                "T3 result " + result + " exceeded ceiling 8.0 for multiplier " + multiplier);
        assertEquals(Math.min(Tier.T3.baseWeight() * multiplier, Tier.T3.ceiling()), result, TOLERANCE);
    }

    @ParameterizedTest(name = "rejected multiplier {0} raises coded validation error")
    @MethodSource("rejectedMultipliers")
    void rejectedMultiplierRaisesCodedValidationError(Double multiplier) {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier));
        assertEquals("multiplier", ex.field());
    }

    @ParameterizedTest(name = "tier order holds for multiplier {0}")
    @MethodSource("acceptedMultipliers")
    void tierOrderHoldsForEveryAcceptedMultiplier(Double multiplier) {
        double t1 = calculator.compute(Tier.T1, multiplier);
        double t2 = calculator.compute(Tier.T2, multiplier);
        double t3 = calculator.compute(Tier.T3, multiplier);
        assertTrue(t1 <= t2 + TOLERANCE, "T1 must not outrank T2 for multiplier " + multiplier);
        assertTrue(t2 <= t3 + TOLERANCE, "T2 must not outrank T3 for multiplier " + multiplier);
    }

    @Test
    void infiniteMultiplierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, Double.POSITIVE_INFINITY));
        assertEquals("multiplier", ex.field());
    }

    @ParameterizedTest(name = "null tier with multiplier {0} raises coded validation error")
    @ValueSource(doubles = {0.0d, 1.0d, 1.0e6d})
    void nullTierRaisesCodedValidationError(double multiplier) {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, multiplier));
        assertEquals("tier", ex.field());
    }
}
