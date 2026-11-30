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
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Falsification suite for {@link EffectiveWeightCalculator}.
 *
 * <p>This test does not try to confirm that the calculator works. It tries to
 * break it: it feeds extreme and malformed multipliers that the original brief
 * never enumerated and asserts that the tier ceilings are never breached and
 * that every rejected input produces the coded validation error.
 *
 * <p>Epistemic status of each assertion: VERIFIED by execution of this suite.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private static final double EPSILON = 1e-9d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The falsification matrix. Values are deliberately hostile: zero, the
     * identity, the exact T1 ceiling ratio, values above every ceiling, a
     * million, and the three malformed classes (negative, NaN, null).
     */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d);
    }

    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0d, -0.0001d, Double.NaN, Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY, null);
    }

    @ParameterizedTest(name = "T1 accepts multiplier {0} and never exceeds 1.5")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 hard ceiling holds for every accepted multiplier")
    void t1NeverExceedsCeiling(Double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);
        assertTrue(result <= Tier.T1.ceiling() + EPSILON,
                "T1 result " + result + " exceeded ceiling 1.5 for multiplier " + multiplier);
        assertTrue(result >= 0.0d, "T1 result must never be negative");
    }

    @ParameterizedTest(name = "T2 accepts multiplier {0} and never exceeds 4.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 ceiling holds for every accepted multiplier")
    void t2NeverExceedsCeiling(Double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);
        assertTrue(result <= Tier.T2.ceiling() + EPSILON,
                "T2 result " + result + " exceeded ceiling 4.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 accepts multiplier {0} and never exceeds 8.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 ceiling holds for every accepted multiplier")
    void t3NeverExceedsCeiling(Double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);
        assertTrue(result <= Tier.T3.ceiling() + EPSILON,
                "T3 result " + result + " exceeded ceiling 8.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T1 rejects multiplier {0} with coded error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("T1 rejects malformed multipliers with WeightValidationException")
    void t1RejectsMalformedMultiplier(Double multiplier) {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier));
        assertEquals("multiplier", ex.field(),
                "rejection must be coded against the multiplier field");
    }

    @ParameterizedTest(name = "T2 rejects multiplier {0} with coded error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("T2 rejects malformed multipliers with WeightValidationException")
    void t2RejectsMalformedMultiplier(Double multiplier) {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T2, multiplier));
        assertEquals("multiplier", ex.field());
    }

    @ParameterizedTest(name = "T3 rejects multiplier {0} with coded error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("T3 rejects malformed multipliers with WeightValidationException")
    void t3RejectsMalformedMultiplier(Double multiplier) {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T3, multiplier));
        assertEquals("multiplier", ex.field());
    }

    @Test
    @DisplayName("null tier is rejected with a coded error")
    void nullTierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", ex.field());
    }

    @Test
    @DisplayName("tier order T3 > T2 > T1 holds at the identity multiplier")
    void tierOrderHoldsAtIdentity() {
        double t1 = calculator.compute(Tier.T1, 1.0d);
        double t2 = calculator.compute(Tier.T2, 1.0d);
        double t3 = calculator.compute(Tier.T3, 1.0d);
        assertTrue(t3 > t2, "T3 must outrank T2 at identity");
        assertTrue(t2 > t1, "T2 must outrank T1 at identity");
    }

    @Test
    @DisplayName("tier order is preserved even when every tier is saturated")
    void tierOrderHoldsWhenSaturated() {
        double t1 = calculator.compute(Tier.T1, 1_000_000.0d);
        double t2 = calculator.compute(Tier.T2, 1_000_000.0d);
        double t3 = calculator.compute(Tier.T3, 1_000_000.0d);
        assertEquals(Tier.T1.ceiling(), t1, EPSILON);
        assertEquals(Tier.T2.ceiling(), t2, EPSILON);
        assertEquals(Tier.T3.ceiling(), t3, EPSILON);
        assertTrue(t3 > t2 && t2 > t1, "saturated ceilings must still be strictly ordered");
    }

    @Test
    @DisplayName("the tested matrix size is reported for the blocking CI job")
    void matrixSizeIsReported() {
        List<Double> accepted = acceptedMultipliers().toList();
        List<Double> rejected = rejectedMultipliers().toList();
        int matrixSize = (accepted.size() + rejected.size()) * Tier.values().length;
        List<String> report = new ArrayList<>();
        report.add("accepted=" + accepted.size());
        report.add("rejected=" + rejected.size());
        report.add("tiers=" + Tier.values().length);
        report.add("matrix=" + matrixSize);
        System.out.println("FALSIFICATION_MATRIX " + String.join(" ", report));
        assertTrue(matrixSize >= 36,
                "falsification matrix must cover at least 36 tier/multiplier combinations, was " + matrixSize);
    }
}
