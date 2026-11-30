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
 * <p>The goal is not to confirm that the calculator works, but to actively try
 * to break it with multipliers the original brief never enumerated: zero,
 * fractional, huge, negative, NaN, null and infinite values. Every accepted
 * result must stay at or below the tier ceiling; every rejected value must
 * surface the coded {@link WeightValidationException}.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The accepted multiplier matrix. Kept as a single source so the size of the
     * tested matrix can be reported and asserted.
     */
    static final double[] ACCEPTED_MULTIPLIERS = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d};

    /**
     * The rejected multiplier matrix: negative, NaN and infinities.
     */
    static final Double[] REJECTED_MULTIPLIERS = {-1.0d, -0.0001d, -1_000_000.0d, Double.NaN,
            Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY};

    static Stream<Arguments> acceptedMatrix() {
        List<Arguments> cases = new ArrayList<>();
        for (Tier tier : Tier.values()) {
            for (double multiplier : ACCEPTED_MULTIPLIERS) {
                cases.add(Arguments.of(tier, multiplier));
            }
        }
        return cases.stream();
    }

    static Stream<Arguments> rejectedMatrix() {
        List<Arguments> cases = new ArrayList<>();
        for (Tier tier : Tier.values()) {
            for (Double multiplier : REJECTED_MULTIPLIERS) {
                cases.add(Arguments.of(tier, multiplier));
            }
        }
        return cases.stream();
    }

    @ParameterizedTest(name = "{0} x {1} stays within ceiling")
    @MethodSource("acceptedMatrix")
    @DisplayName("accepted multipliers never push a tier above its ceiling")
    void acceptedMultipliersNeverExceedCeiling(Tier tier, double multiplier) {
        double effective = calculator.compute(tier, multiplier);

        assertTrue(effective <= tier.ceiling(),
                () -> "effective weight " + effective + " exceeded ceiling " + tier.ceiling()
                        + " for " + tier + " x " + multiplier);
        assertTrue(effective >= 0.0d,
                () -> "effective weight must never be negative, got " + effective);
    }

    @ParameterizedTest(name = "{0} x {1} is rejected")
    @MethodSource("rejectedMatrix")
    @DisplayName("malformed multipliers raise the coded validation error")
    void malformedMultipliersAreRejected(Tier tier, Double multiplier) {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(tier, multiplier));
        assertEquals("multiplier", error.field(),
                "rejection must be attributed to the multiplier field");
    }

    @Test
    @DisplayName("T1 hard ceiling of 1.5 holds for every accepted multiplier")
    void t1NeverExceedsHardCeiling() {
        for (double multiplier : ACCEPTED_MULTIPLIERS) {
            double effective = calculator.compute(Tier.T1, multiplier);
            assertTrue(effective <= 1.5d,
                    () -> "T1 exceeded 1.5 for multiplier " + multiplier + ": " + effective);
        }
    }

    @Test
    @DisplayName("T2 and T3 ceilings of 4.0 and 8.0 hold for every accepted multiplier")
    void t2AndT3NeverExceedTheirCeilings() {
        for (double multiplier : ACCEPTED_MULTIPLIERS) {
            assertTrue(calculator.compute(Tier.T2, multiplier) <= 4.0d,
                    () -> "T2 exceeded 4.0 for multiplier " + multiplier);
            assertTrue(calculator.compute(Tier.T3, multiplier) <= 8.0d,
                    () -> "T3 exceeded 8.0 for multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("tier order T3 > T2 > T1 is preserved at the ceiling")
    void tierOrderIsPreservedAtTheCeiling() {
        double huge = 1_000_000.0d;
        double t1 = calculator.compute(Tier.T1, huge);
        double t2 = calculator.compute(Tier.T2, huge);
        double t3 = calculator.compute(Tier.T3, huge);

        assertTrue(t3 > t2, () -> "T3 (" + t3 + ") must outrank T2 (" + t2 + ")");
        assertTrue(t2 > t1, () -> "T2 (" + t2 + ") must outrank T1 (" + t1 + ")");
    }

    @Test
    @DisplayName("a null multiplier is rejected with the coded validation error")
    void nullMultiplierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, null));
        assertEquals("multiplier", error.field());
    }

    @Test
    @DisplayName("a null tier is rejected with the coded validation error")
    void nullTierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", error.field());
    }

    @Test
    @DisplayName("the same inputs always produce a bit-identical result")
    void computationIsDeterministic() {
        for (Tier tier : Tier.values()) {
            for (double multiplier : ACCEPTED_MULTIPLIERS) {
                double first = calculator.compute(tier, multiplier);
                double second = calculator.compute(tier, multiplier);
                assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                        () -> "non-deterministic result for " + tier + " x " + multiplier);
            }
        }
    }

    @Test
    @DisplayName("the tested matrix is non-trivial and its size is reported")
    void matrixSizeIsReported() {
        int accepted = Tier.values().length * ACCEPTED_MULTIPLIERS.length;
        int rejected = Tier.values().length * REJECTED_MULTIPLIERS.length;
        int total = accepted + rejected;

        assertTrue(total >= 30,
                () -> "falsification matrix too small to be meaningful: " + total + " cases");
        System.out.println("EffectiveWeightCalculator falsification matrix: "
                + accepted + " accepted + " + rejected + " rejected = " + total + " cases");
    }
}
