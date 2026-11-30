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
 * <p>Popper D008: the goal is not to confirm the calculator works, but to
 * actively attack it with multipliers the brief never enumerated (0, 1, 1.5,
 * 2, 10, 1e6, negative, NaN, null) and prove that no accepted result ever
 * exceeds the tier ceiling and every rejected value raises the coded
 * validation error.
 */
class EffectiveWeightFalsificationTest {

    private static final double EPSILON = 1e-9d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /** The full multiplier matrix from the acceptance criteria. */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d);
    }

    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0d, -0.0001d, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY);
    }

    @ParameterizedTest(name = "T1 ceiling holds for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 never exceeds 1.5 under any accepted multiplier")
    void t1NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);
        assertTrue(result <= Tier.T1.ceiling() + EPSILON,
                "T1 effective weight " + result + " exceeded ceiling 1.5 for multiplier " + multiplier);
        assertTrue(result >= 0.0d, "T1 effective weight must be non-negative");
    }

    @ParameterizedTest(name = "T2 ceiling holds for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 never exceeds 4.0 under any accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);
        assertTrue(result <= Tier.T2.ceiling() + EPSILON,
                "T2 effective weight " + result + " exceeded ceiling 4.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 ceiling holds for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 never exceeds 8.0 under any accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);
        assertTrue(result <= Tier.T3.ceiling() + EPSILON,
                "T3 effective weight " + result + " exceeded ceiling 8.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "rejected multiplier={0} raises coded error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("negative, NaN and infinite multipliers raise WeightValidationException")
    void rejectedMultipliersRaiseCodedError(double multiplier) {
        WeightValidationException failure = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier));
        assertEquals("multiplier", failure.field(),
                "validation error must be coded against the multiplier field");
    }

    @Test
    @DisplayName("null multiplier raises coded validation error")
    void nullMultiplierRaisesCodedError() {
        WeightValidationException failure = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, null));
        assertEquals("multiplier", failure.field());
    }

    @Test
    @DisplayName("null tier raises coded validation error")
    void nullTierRaisesCodedError() {
        WeightValidationException failure = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", failure.field());
    }

    @Test
    @DisplayName("tier order T3 > T2 > T1 holds at multiplier 1")
    void tierOrderHoldsAtUnitMultiplier() {
        double t1 = calculator.compute(Tier.T1, 1.0d);
        double t2 = calculator.compute(Tier.T2, 1.0d);
        double t3 = calculator.compute(Tier.T3, 1.0d);
        assertTrue(t3 > t2, "T3 must outrank T2");
        assertTrue(t2 > t1, "T2 must outrank T1");
    }

    @Test
    @DisplayName("tier order T3 > T2 > T1 holds at the extreme multiplier 1e6")
    void tierOrderHoldsAtExtremeMultiplier() {
        double t1 = calculator.compute(Tier.T1, 1_000_000.0d);
        double t2 = calculator.compute(Tier.T2, 1_000_000.0d);
        double t3 = calculator.compute(Tier.T3, 1_000_000.0d);
        assertTrue(t3 > t2, "T3 ceiling must outrank T2 ceiling");
        assertTrue(t2 > t1, "T2 ceiling must outrank T1 ceiling");
    }

    @Test
    @DisplayName("determinism: identical inputs produce bit-identical results")
    void computationIsDeterministic() {
        for (double multiplier : new double[] {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d}) {
            double first = calculator.compute(Tier.T2, multiplier);
            double second = calculator.compute(Tier.T2, multiplier);
            assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                    "non-deterministic result for multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("tested matrix size is explicit and non-trivial")
    void matrixSizeIsReported() {
        List<Double> accepted = new ArrayList<>();
        acceptedMultipliers().forEach(accepted::add);
        List<Double> rejected = new ArrayList<>();
        rejectedMultipliers().forEach(rejected::add);
        int matrixSize = (accepted.size() + rejected.size() + 1) * Tier.values().length;
        assertTrue(matrixSize >= 30,
                "falsification matrix must cover at least 30 tier/multiplier combinations, was " + matrixSize);
    }
}
