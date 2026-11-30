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
 * Falsification suite for the canonical effective-weight resolver.
 *
 * <p>Attacks {@link EffectiveWeightCalculator} with the full multiplier matrix
 * required by the acceptance criteria: 0, 1, 1.5, 2, 10, 1e6, negative, NaN and
 * null. The matrix is applied to every tier so that the T1 hard ceiling (1.5),
 * the T2 ceiling (4.0) and the T3 ceiling (8.0) are each proven for inputs the
 * original brief never enumerated.
 *
 * <p>Every accepted result is asserted with an explicit tolerance; every
 * rejected value is asserted to raise the coded {@link WeightValidationException}
 * with the expected field name.
 */
class EffectiveWeightFalsificationTest {

    private static final double EPSILON = 1e-9;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The accepted (finite, non-negative) multiplier matrix. Each entry is
     * paired with the expected clamped result for the tier under test.
     */
    static Stream<Arguments> acceptedMatrix() {
        double[] multipliers = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1.0e6d};
        Stream.Builder<Arguments> builder = Stream.builder();
        for (Tier tier : Tier.values()) {
            for (double multiplier : multipliers) {
                builder.add(Arguments.of(tier, multiplier, expected(tier, multiplier)));
            }
        }
        return builder.build();
    }

    /**
     * The rejected multiplier matrix: negative, NaN and null. Each must raise a
     * typed validation error naming the multiplier field.
     */
    static Stream<Arguments> rejectedMatrix() {
        Stream.Builder<Arguments> builder = Stream.builder();
        for (Tier tier : Tier.values()) {
            builder.add(Arguments.of(tier, -1.0d));
            builder.add(Arguments.of(tier, -1.0e6d));
            builder.add(Arguments.of(tier, Double.NaN));
            builder.add(Arguments.of(tier, (Double) null));
        }
        return builder.build();
    }

    private static double expected(Tier tier, double multiplier) {
        double raw = tier.baseWeight() * multiplier;
        return Math.min(raw, tier.ceiling());
    }

    @ParameterizedTest(name = "{0} x {1} -> {2}")
    @MethodSource("acceptedMatrix")
    void acceptedMultipliersNeverExceedTierCeiling(Tier tier, double multiplier, double expected) {
        double actual = calculator.compute(tier, multiplier);
        assertEquals(expected, actual, EPSILON);
        assertTrue(actual <= tier.ceiling() + EPSILON,
                () -> tier + " exceeded its ceiling " + tier.ceiling() + " for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "{0} x {1} rejected")
    @MethodSource("rejectedMatrix")
    void rejectedMultipliersRaiseCodedValidationError(Tier tier, Double multiplier) {
        WeightValidationException ex =
                assertThrows(WeightValidationException.class, () -> calculator.compute(tier, multiplier));
        assertEquals("multiplier", ex.field());
    }

    @Test
    void t1HardCeilingHoldsForEveryAcceptedMultiplier() {
        double[] multipliers = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1.0e6d};
        for (double multiplier : multipliers) {
            double actual = calculator.compute(Tier.T1, multiplier);
            assertTrue(actual <= 1.5d + EPSILON,
                    () -> "T1 exceeded 1.5 for multiplier " + multiplier + " (got " + actual + ")");
        }
    }

    @Test
    void t2CeilingHoldsForEveryAcceptedMultiplier() {
        double[] multipliers = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1.0e6d};
        for (double multiplier : multipliers) {
            double actual = calculator.compute(Tier.T2, multiplier);
            assertTrue(actual <= 4.0d + EPSILON,
                    () -> "T2 exceeded 4.0 for multiplier " + multiplier + " (got " + actual + ")");
        }
    }

    @Test
    void t3CeilingHoldsForEveryAcceptedMultiplier() {
        double[] multipliers = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1.0e6d};
        for (double multiplier : multipliers) {
            double actual = calculator.compute(Tier.T3, multiplier);
            assertTrue(actual <= 8.0d + EPSILON,
                    () -> "T3 exceeded 8.0 for multiplier " + multiplier + " (got " + actual + ")");
        }
    }

    @Test
    void testedMatrixSizeIsExplicit() {
        long accepted = acceptedMatrix().count();
        long rejected = rejectedMatrix().count();
        assertEquals(18L, accepted, "accepted matrix must cover 3 tiers x 6 multipliers");
        assertEquals(12L, rejected, "rejected matrix must cover 3 tiers x 4 invalid values");
        assertEquals(30L, accepted + rejected, "total falsification matrix size");
    }
}
