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
 * Falsification suite for the canonical effective-weight resolver.
 *
 * <p>Epistemic stance (Popper D008): a green run is a failed attempt to break the
 * resolver, not a proof that it works. Each case therefore tries to push a tier
 * past its ceiling or to smuggle an unusable multiplier through the validation
 * gate, and asserts the exact outcome the contract promises.</p>
 *
 * <p>Matrix size is reported by {@link #matrixSize()} so the CI report can state
 * how many input combinations were actually exercised.</p>
 */
class EffectiveWeightCalculatorFalsificationTest {

    private static final double EPSILON = 1e-9d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The accepted multiplier matrix: zero, identity, the T1 boundary, values that
     * would overshoot every ceiling, and a value large enough to expose overflow.
     */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d);
    }

    /**
     * The rejected multiplier matrix: negative, NaN and null.
     */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0d, -0.0001d, Double.NaN, null);
    }

    /**
     * Number of (tier, multiplier) combinations the suite exercises.
     */
    static int matrixSize() {
        long accepted = acceptedMultipliers().count();
        long rejected = rejectedMultipliers().count();
        return (int) ((accepted + rejected) * Tier.values().length);
    }

    @Test
    @DisplayName("matrix covers every tier against every accepted and rejected multiplier")
    void matrixSizeIsNonTrivial() {
        // 3 tiers x (6 accepted + 4 rejected) = 30 combinations.
        assertEquals(30, matrixSize(), "falsification matrix must stay at 30 combinations");
    }

    @ParameterizedTest(name = "T1 with multiplier {0} never exceeds 1.5")
    @MethodSource("acceptedMultipliers")
    void t1NeverExceedsItsHardCeiling(double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);

        assertTrue(result <= Tier.T1.ceiling() + EPSILON,
                "T1 result " + result + " exceeded hard ceiling 1.5 for multiplier " + multiplier);
        assertEquals(Math.min(Tier.T1.baseWeight() * multiplier, Tier.T1.ceiling()), result, EPSILON,
                "T1 result must equal min(base * multiplier, ceiling)");
    }

    @ParameterizedTest(name = "T2 with multiplier {0} never exceeds 4.0")
    @MethodSource("acceptedMultipliers")
    void t2NeverExceedsItsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);

        assertTrue(result <= Tier.T2.ceiling() + EPSILON,
                "T2 result " + result + " exceeded ceiling 4.0 for multiplier " + multiplier);
        assertEquals(Math.min(Tier.T2.baseWeight() * multiplier, Tier.T2.ceiling()), result, EPSILON,
                "T2 result must equal min(base * multiplier, ceiling)");
    }

    @ParameterizedTest(name = "T3 with multiplier {0} never exceeds 8.0")
    @MethodSource("acceptedMultipliers")
    void t3NeverExceedsItsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);

        assertTrue(result <= Tier.T3.ceiling() + EPSILON,
                "T3 result " + result + " exceeded ceiling 8.0 for multiplier " + multiplier);
        assertEquals(Math.min(Tier.T3.baseWeight() * multiplier, Tier.T3.ceiling()), result, EPSILON,
                "T3 result must equal min(base * multiplier, ceiling)");
    }

    @ParameterizedTest(name = "multiplier {0} is rejected with a coded validation error")
    @MethodSource("rejectedMultipliers")
    void rejectedMultipliersRaiseCodedValidationError(Double multiplier) {
        for (Tier tier : Tier.values()) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(tier, multiplier),
                    "tier " + tier + " must reject multiplier " + multiplier);
            assertEquals("multiplier", error.field(),
                    "validation error must be coded against the multiplier field");
        }
    }

    @ParameterizedTest(name = "infinite multiplier {0} is rejected")
    @ValueSource(doubles = {Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY})
    void infiniteMultipliersAreRejected(double multiplier) {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier));
        assertEquals("multiplier", error.field());
    }

    @Test
    @DisplayName("a null tier is rejected with a coded validation error")
    void nullTierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", error.field());
    }

    @Test
    @DisplayName("tier order T3 > T2 > T1 holds at every accepted multiplier")
    void tierOrderHoldsAcrossTheMatrix() {
        acceptedMultipliers().forEach(multiplier -> {
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);

            assertTrue(t3 >= t2, "T3 (" + t3 + ") must not rank below T2 (" + t2
                    + ") at multiplier " + multiplier);
            assertTrue(t2 >= t1, "T2 (" + t2 + ") must not rank below T1 (" + t1
                    + ") at multiplier " + multiplier);
        });
    }

    @Test
    @DisplayName("the same inputs always produce a bit-identical result")
    void resolutionIsDeterministic() {
        for (Tier tier : Tier.values()) {
            for (double multiplier : new double[] {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d}) {
                double first = calculator.compute(tier, multiplier);
                double second = calculator.compute(tier, multiplier);
                assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                        "resolution of " + tier + " at " + multiplier + " must be bit-identical");
            }
        }
    }
}
