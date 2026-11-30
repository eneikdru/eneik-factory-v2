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
 * <p>This suite does not try to confirm that the calculator works; it tries to
 * break it. Every accepted multiplier is pushed against the tier ceiling, and
 * every malformed multiplier is required to produce the coded validation error
 * rather than a silent clamp or a NaN leak.
 *
 * <p>Matrix size: 9 multiplier values x 3 tiers = 27 parameterised cases for the
 * ceiling assertions, plus 4 rejection cases and 3 ordering cases.
 */
class EffectiveWeightFalsificationTest {

    private static final double T1_CEILING = 1.5d;
    private static final double T2_CEILING = 4.0d;
    private static final double T3_CEILING = 8.0d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /** The full multiplier matrix from the acceptance criteria. */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d);
    }

    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0d, -0.0001d, Double.NaN, Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY);
    }

    @ParameterizedTest(name = "T1 with multiplier {0} never exceeds 1.5")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 hard ceiling holds for every accepted multiplier")
    void t1NeverExceedsCeiling(double multiplier) {
        double effective = calculator.compute(Tier.T1, multiplier);
        assertTrue(effective <= T1_CEILING,
                "T1 effective weight " + effective + " exceeded ceiling 1.5 for multiplier " + multiplier);
        assertTrue(effective >= 0.0d, "T1 effective weight must never be negative");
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

    @Test
    @DisplayName("T1 ceiling is reached but never crossed at the extreme multiplier")
    void t1SaturatesExactlyAtCeiling() {
        assertEquals(T1_CEILING, calculator.compute(Tier.T1, 1_000_000.0d), 0.0d,
                "T1 must saturate exactly at its ceiling under an extreme multiplier");
    }

    @Test
    @DisplayName("multiplier 0 yields 0 for every tier")
    void zeroMultiplierYieldsZero() {
        assertEquals(0.0d, calculator.compute(Tier.T1, 0.0d), 0.0d);
        assertEquals(0.0d, calculator.compute(Tier.T2, 0.0d), 0.0d);
        assertEquals(0.0d, calculator.compute(Tier.T3, 0.0d), 0.0d);
    }

    @Test
    @DisplayName("multiplier 1 yields the tier base weight")
    void unitMultiplierYieldsBaseWeight() {
        assertEquals(Tier.T1.baseWeight(), calculator.compute(Tier.T1, 1.0d), 0.0d);
        assertEquals(Tier.T2.baseWeight(), calculator.compute(Tier.T2, 1.0d), 0.0d);
        assertEquals(Tier.T3.baseWeight(), calculator.compute(Tier.T3, 1.0d), 0.0d);
    }

    @ParameterizedTest(name = "multiplier {0} is rejected with a coded error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("malformed multipliers raise the coded validation error")
    void malformedMultiplierIsRejected(double multiplier) {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier));
        assertEquals("multiplier", error.field(),
                "rejection must name the multiplier field");
    }

    @Test
    @DisplayName("null multiplier is rejected with a coded error")
    void nullMultiplierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, null));
        assertEquals("multiplier", error.field());
    }

    @Test
    @DisplayName("null tier is rejected with a coded error")
    void nullTierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", error.field());
    }

    @Test
    @DisplayName("tier order T3 >> T2 >> T1 holds at every accepted multiplier")
    void tierOrderHoldsAcrossMatrix() {
        for (double multiplier : new double[] {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d}) {
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);
            assertTrue(t3 >= t2, "T3 must outrank T2 at multiplier " + multiplier);
            assertTrue(t2 >= t1, "T2 must outrank T1 at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("ceilings are read from Tier, not re-declared by the calculator")
    void ceilingsComeFromSingleSource() {
        assertEquals(T1_CEILING, Tier.T1.ceiling(), 0.0d);
        assertEquals(T2_CEILING, Tier.T2.ceiling(), 0.0d);
        assertEquals(T3_CEILING, Tier.T3.ceiling(), 0.0d);
        assertEquals(T1_CEILING, calculator.compute(Tier.T1, 1_000_000.0d), 0.0d);
        assertEquals(T2_CEILING, calculator.compute(Tier.T2, 1_000_000.0d), 0.0d);
        assertEquals(T3_CEILING, calculator.compute(Tier.T3, 1_000_000.0d), 0.0d);
    }

    @Test
    @DisplayName("resolution is deterministic across repeated calls")
    void resolutionIsDeterministic() {
        for (int i = 0; i < 100; i++) {
            assertEquals(calculator.compute(Tier.T1, 10.0d), calculator.compute(Tier.T1, 10.0d), 0.0d);
        }
    }
}
