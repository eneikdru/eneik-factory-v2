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
 * <p>The goal is not to confirm that the calculator works on friendly input, but
 * to attack it with extreme and malformed multipliers and try to break the tier
 * ceilings. Every accepted result must stay at or below the tier ceiling; every
 * rejected input must raise the coded {@link WeightValidationException}.
 */
class EffectiveWeightFalsificationTest {

    private static final double TOLERANCE = 1e-9d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /** Accepted multipliers: the calculator must clamp, never exceed the ceiling. */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d, Double.MAX_VALUE);
    }

    /** Rejected multipliers: each must produce a coded validation error. */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-0.0001d, -1.0d, -1_000_000.0d, Double.NaN,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY);
    }

    @ParameterizedTest(name = "T1 ceiling holds for multiplier {0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 never exceeds its hard ceiling of 1.5")
    void t1NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);
        assertTrue(result <= Tier.T1.ceiling() + TOLERANCE,
                "T1 result " + result + " exceeded ceiling " + Tier.T1.ceiling()
                        + " for multiplier " + multiplier);
        assertTrue(result >= 0.0d, "T1 result must be non-negative, was " + result);
    }

    @ParameterizedTest(name = "T2 ceiling holds for multiplier {0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 never exceeds its ceiling of 4.0")
    void t2NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);
        assertTrue(result <= Tier.T2.ceiling() + TOLERANCE,
                "T2 result " + result + " exceeded ceiling " + Tier.T2.ceiling()
                        + " for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 ceiling holds for multiplier {0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 never exceeds its ceiling of 8.0")
    void t3NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);
        assertTrue(result <= Tier.T3.ceiling() + TOLERANCE,
                "T3 result " + result + " exceeded ceiling " + Tier.T3.ceiling()
                        + " for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "rejected multiplier {0} raises coded error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("Malformed multipliers raise WeightValidationException on the multiplier field")
    void malformedMultipliersAreRejected(double multiplier) {
        for (Tier tier : Tier.values()) {
            WeightValidationException ex = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(tier, multiplier),
                    "Expected rejection for tier " + tier + " and multiplier " + multiplier);
            assertEquals("multiplier", ex.field(),
                    "Rejection must be coded against the multiplier field");
        }
    }

    @Test
    @DisplayName("A null multiplier is rejected, not silently treated as zero")
    void nullMultiplierIsRejected() {
        for (Tier tier : Tier.values()) {
            WeightValidationException ex = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(tier, null));
            assertEquals("multiplier", ex.field());
        }
    }

    @Test
    @DisplayName("A null tier is rejected on the tier field")
    void nullTierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", ex.field());
    }

    @ParameterizedTest(name = "tier {0} clamps exactly at its ceiling")
    @ValueSource(strings = {"T1", "T2", "T3"})
    @DisplayName("An enormous multiplier clamps exactly to the ceiling, not above it")
    void enormousMultiplierClampsExactlyToCeiling(String tierName) {
        Tier tier = Tier.valueOf(tierName);
        double result = calculator.compute(tier, 1e6d);
        assertEquals(tier.ceiling(), result, TOLERANCE,
                tierName + " must clamp exactly to its ceiling under a huge multiplier");
    }

    @Test
    @DisplayName("Tier order is preserved: T3 > T2 > T1 at any shared multiplier")
    void tierOrderIsPreserved() {
        for (double multiplier : new double[] {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1e6d}) {
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);
            assertTrue(t3 > t2, "T3 must outrank T2 at multiplier " + multiplier);
            assertTrue(t2 > t1, "T2 must outrank T1 at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("The same inputs always produce a bit-identical result")
    void computationIsDeterministic() {
        double first = calculator.compute(Tier.T2, 1.7d);
        for (int i = 0; i < 100; i++) {
            assertEquals(first, calculator.compute(Tier.T2, 1.7d), 0.0d,
                    "Repeated computation must be bit-identical");
        }
    }
}
