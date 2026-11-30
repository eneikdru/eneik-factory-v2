package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Falsification suite for the effective-weight resolver.
 *
 * <p>Attacks {@link EffectiveWeightCalculator} with a parameterised matrix of
 * multipliers the original brief never enumerated (0, 1, 1.5, 2, 10, 1e6,
 * negative, NaN, null) across every tier, so the T1 hard ceiling and the tier
 * ordering are proven for adversarial inputs rather than a hand-picked few.
 *
 * <p>Every accepted result is asserted to be at most the tier ceiling; every
 * rejected value is asserted to raise the coded {@link WeightValidationException}
 * naming the offending field. The matrix size is asserted explicitly so the
 * report can state how many cases were exercised.
 */
class EffectiveWeightFalsificationTest {

    private static final double EPSILON = 1e-9d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The full multiplier matrix. {@code null} and {@code NaN} are represented
     * as {@link Double} so they can flow through the same parameterised test.
     */
    static Stream<Double> multiplierMatrix() {
        return Stream.of(
                0.0d,
                1.0d,
                1.5d,
                2.0d,
                10.0d,
                1.0e6d,
                -1.0d,
                -0.0001d,
                Double.NaN,
                null);
    }

    static Stream<Arguments> tierAndMultiplier() {
        return multiplierMatrix().flatMap(multiplier -> Stream.of(
                Arguments.of(Tier.T1, multiplier),
                Arguments.of(Tier.T2, multiplier),
                Arguments.of(Tier.T3, multiplier)));
    }

    @Test
    void matrixCoversEveryEnumeratedValueForEveryTier() {
        long cases = tierAndMultiplier().count();
        assertEquals(30L, cases,
                "falsification matrix must exercise 10 multipliers x 3 tiers");
    }

    @ParameterizedTest(name = "tier={0} multiplier={1}")
    @MethodSource("tierAndMultiplier")
    void everyAcceptedResultIsAtMostTheTierCeilingAndEveryRejectedValueIsCoded(
            Tier tier, Double multiplier) {
        if (isRejected(multiplier)) {
            WeightValidationException error = assertThrows(
                    WeightValidationException.class,
                    () -> calculator.compute(tier, multiplier),
                    "multiplier " + multiplier + " must be rejected for " + tier);
            assertEquals("multiplier", error.field(),
                    "rejection must name the multiplier field");
            return;
        }

        double effective = calculator.compute(tier, multiplier);
        assertTrue(effective <= tier.ceiling() + EPSILON,
                "effective weight " + effective + " exceeded ceiling "
                        + tier.ceiling() + " for " + tier + " at multiplier " + multiplier);
        assertTrue(effective >= 0.0d,
                "effective weight must never be negative for " + tier);
    }

    @ParameterizedTest(name = "T1 ceiling under multiplier={0}")
    @MethodSource("multiplierMatrix")
    void t1NeverExceedsHardCeilingOfOnePointFive(Double multiplier) {
        if (isRejected(multiplier)) {
            assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T1, multiplier));
            return;
        }
        double effective = calculator.compute(Tier.T1, multiplier);
        assertTrue(effective <= 1.5d + EPSILON,
                "T1 must never exceed 1.5, was " + effective + " at multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T2 ceiling under multiplier={0}")
    @MethodSource("multiplierMatrix")
    void t2NeverExceedsCeilingOfFour(Double multiplier) {
        if (isRejected(multiplier)) {
            assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T2, multiplier));
            return;
        }
        double effective = calculator.compute(Tier.T2, multiplier);
        assertTrue(effective <= 4.0d + EPSILON,
                "T2 must never exceed 4.0, was " + effective + " at multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 ceiling under multiplier={0}")
    @MethodSource("multiplierMatrix")
    void t3NeverExceedsCeilingOfEight(Double multiplier) {
        if (isRejected(multiplier)) {
            assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T3, multiplier));
            return;
        }
        double effective = calculator.compute(Tier.T3, multiplier);
        assertTrue(effective <= 8.0d + EPSILON,
                "T3 must never exceed 8.0, was " + effective + " at multiplier " + multiplier);
    }

    @Test
    void tierOrderIsPreservedAtEveryAcceptedMultiplier() {
        for (Double multiplier : multiplierMatrix().toList()) {
            if (isRejected(multiplier)) {
                continue;
            }
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);
            assertTrue(t1 <= t2 + EPSILON,
                    "T1 must not outrank T2 at multiplier " + multiplier);
            assertTrue(t2 <= t3 + EPSILON,
                    "T2 must not outrank T3 at multiplier " + multiplier);
        }
    }

    @Test
    void nullTierIsRejectedNamingTheTierField() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", error.field());
    }

    private static boolean isRejected(Double multiplier) {
        return multiplier == null
                || multiplier.isNaN()
                || multiplier.isInfinite()
                || multiplier < 0.0d;
    }
}
