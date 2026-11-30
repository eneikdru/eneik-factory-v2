package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Falsification suite for {@link EffectiveWeightCalculator}.
 *
 * <p>Purpose: actively try to break the tier ceilings with multipliers the
 * original brief never enumerated. A green run here is a failed attempt at
 * falsification, not a proof of correctness.
 *
 * <p>Matrix: {0, 1, 1.5, 2, 10, 1e6} are accepted inputs; {negative, NaN,
 * +Infinity, -Infinity, null} are rejected inputs that must raise the coded
 * {@link WeightValidationException}.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private static final double TOLERANCE = 1e-9d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /** Accepted multipliers: every one of these must resolve without error. */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d);
    }

    /** Rejected multipliers: every one of these must raise a coded error. */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0d, -0.0001d, -1_000_000.0d, Double.NaN,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, null);
    }

    static Stream<Arguments> acceptedMatrix() {
        List<Arguments> rows = new ArrayList<>();
        for (Tier tier : Tier.values()) {
            acceptedMultipliers().forEach(m -> rows.add(Arguments.of(tier, m)));
        }
        return rows.stream();
    }

    static Stream<Arguments> rejectedMatrix() {
        List<Arguments> rows = new ArrayList<>();
        for (Tier tier : Tier.values()) {
            rejectedMultipliers().forEach(m -> rows.add(Arguments.of(tier, m)));
        }
        return rows.stream();
    }

    @ParameterizedTest(name = "{0} x {1} never exceeds the tier ceiling")
    @MethodSource("acceptedMatrix")
    @DisplayName("Accepted multipliers are clamped to the tier ceiling")
    void acceptedMultipliersNeverExceedCeiling(Tier tier, double multiplier) {
        double effective = calculator.compute(tier, multiplier);

        assertTrue(effective <= tier.ceiling() + TOLERANCE,
                () -> "effective weight " + effective + " exceeded ceiling " + tier.ceiling()
                        + " for " + tier + " x " + multiplier);
        assertTrue(effective >= 0.0d,
                () -> "effective weight must never be negative, got " + effective);
        assertEquals(Math.min(tier.baseWeight() * multiplier, tier.ceiling()), effective, TOLERANCE,
                () -> "effective weight must equal min(base * multiplier, ceiling) for "
                        + tier + " x " + multiplier);
    }

    @ParameterizedTest(name = "{0} x {1} raises a coded validation error")
    @MethodSource("rejectedMatrix")
    @DisplayName("Rejected multipliers raise WeightValidationException on the multiplier field")
    void rejectedMultipliersRaiseCodedError(Tier tier, Double multiplier) {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(tier, multiplier),
                () -> "expected a coded validation error for " + tier + " x " + multiplier);

        assertEquals("multiplier", error.field(),
                "the coded error must name the offending field");
    }

    @Test
    @DisplayName("T1 hard ceiling of 1.5 holds for every accepted multiplier")
    void t1CeilingIsAbsolute() {
        for (double multiplier : new double[] {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d}) {
            double effective = calculator.compute(Tier.T1, multiplier);
            assertTrue(effective <= 1.5d + TOLERANCE,
                    () -> "T1 exceeded its hard ceiling 1.5 at multiplier " + multiplier
                            + " (got " + effective + ")");
        }
    }

    @Test
    @DisplayName("Tier order T3 > T2 > T1 is preserved at every accepted multiplier")
    void tierOrderIsPreserved() {
        for (double multiplier : new double[] {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d}) {
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);

            assertTrue(t3 >= t2, () -> "T3 must not fall below T2 at multiplier " + multiplier);
            assertTrue(t2 >= t1, () -> "T2 must not fall below T1 at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("A null tier raises a coded validation error on the tier field")
    void nullTierRaisesCodedError() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", error.field());
    }

    @Test
    @DisplayName("Resolution is deterministic: identical inputs give bit-identical results")
    void resolutionIsDeterministic() {
        for (Tier tier : Tier.values()) {
            for (double multiplier : new double[] {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d}) {
                double first = calculator.compute(tier, multiplier);
                double second = calculator.compute(tier, multiplier);
                assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                        () -> "non-deterministic result for " + tier + " x " + multiplier);
            }
        }
    }

    @Test
    @DisplayName("The tested matrix is non-trivial and reported for the blocking CI job")
    void matrixSizeIsReported() {
        int accepted = (int) acceptedMatrix().count();
        int rejected = (int) rejectedMatrix().count();
        int total = accepted + rejected;

        System.out.println("[falsification] accepted cases=" + accepted
                + " rejected cases=" + rejected + " total=" + total);

        assertTrue(accepted >= Tier.values().length * 6,
                "accepted matrix must cover every tier against every accepted multiplier");
        assertTrue(rejected >= Tier.values().length * 7,
                "rejected matrix must cover every tier against every rejected multiplier");
    }
}
