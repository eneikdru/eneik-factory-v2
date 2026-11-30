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
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Falsification suite for {@link EffectiveWeightCalculator}.
 *
 * <p>Purpose: actively try to break the T1 hard ceiling and the tier ordering with
 * multipliers the original brief never enumerated. A green run here is a failed
 * attempt at falsification, not a proof of correctness.
 */
class EffectiveWeightFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The accepted multiplier matrix. Every value here must resolve to a finite
     * weight at or below the tier ceiling.
     */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d, Double.MAX_VALUE);
    }

    /**
     * The rejected multiplier matrix. Every value here must raise the coded
     * validation error and must never be silently clamped.
     */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-0.0001d, -1.0d, -1_000_000.0d, Double.NaN,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY);
    }

    @ParameterizedTest(name = "T1 multiplier={0} stays at or below 1.5")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 hard ceiling holds for every accepted multiplier")
    void t1NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);
        assertTrue(result <= 1.5d,
                "T1 effective weight must never exceed 1.5 but was " + result
                        + " for multiplier " + multiplier);
        assertTrue(result >= 0.0d, "T1 effective weight must never be negative");
        assertTrue(Double.isFinite(result), "T1 effective weight must be finite");
    }

    @ParameterizedTest(name = "T2 multiplier={0} stays at or below 4.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 ceiling holds for every accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);
        assertTrue(result <= 4.0d,
                "T2 effective weight must never exceed 4.0 but was " + result
                        + " for multiplier " + multiplier);
        assertTrue(Double.isFinite(result), "T2 effective weight must be finite");
    }

    @ParameterizedTest(name = "T3 multiplier={0} stays at or below 8.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 ceiling holds for every accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);
        assertTrue(result <= 8.0d,
                "T3 effective weight must never exceed 8.0 but was " + result
                        + " for multiplier " + multiplier);
        assertTrue(Double.isFinite(result), "T3 effective weight must be finite");
    }

    @ParameterizedTest(name = "rejected multiplier={0} raises WeightValidationException")
    @MethodSource("rejectedMultipliers")
    @DisplayName("Negative, NaN and infinite multipliers raise the coded validation error")
    void rejectedMultipliersRaiseCodedError(double multiplier) {
        for (Tier tier : Tier.values()) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(tier, multiplier),
                    "tier " + tier + " must reject multiplier " + multiplier);
            assertEquals("multiplier", error.field(),
                    "the coded error must name the multiplier field");
        }
    }

    @Test
    @DisplayName("Null multiplier raises the coded validation error for every tier")
    void nullMultiplierRaisesCodedError() {
        for (Tier tier : Tier.values()) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(tier, null));
            assertEquals("multiplier", error.field());
        }
    }

    @Test
    @DisplayName("Null tier raises the coded validation error")
    void nullTierRaisesCodedError() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", error.field());
    }

    @ParameterizedTest(name = "tier order holds at multiplier={0}")
    @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
    @DisplayName("T3 >= T2 >= T1 for every accepted multiplier")
    void tierOrderHolds(double multiplier) {
        double t1 = calculator.compute(Tier.T1, multiplier);
        double t2 = calculator.compute(Tier.T2, multiplier);
        double t3 = calculator.compute(Tier.T3, multiplier);
        assertTrue(t3 >= t2, "T3 (" + t3 + ") must be >= T2 (" + t2 + ")");
        assertTrue(t2 >= t1, "T2 (" + t2 + ") must be >= T1 (" + t1 + ")");
    }

    @Test
    @DisplayName("Resolution is deterministic: identical inputs give bit-identical results")
    void resolutionIsDeterministic() {
        for (Tier tier : Tier.values()) {
            for (double multiplier : new double[] {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d}) {
                double first = calculator.compute(tier, multiplier);
                double second = calculator.compute(tier, multiplier);
                assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                        "resolution must be bit-identical for tier " + tier
                                + " and multiplier " + multiplier);
            }
        }
    }

    @Test
    @DisplayName("The tested matrix size is explicit and non-trivial")
    void matrixSizeIsReported() {
        List<Double> accepted = new ArrayList<>();
        acceptedMultipliers().forEach(accepted::add);
        List<Double> rejected = new ArrayList<>();
        rejectedMultipliers().forEach(rejected::add);
        int tiers = Tier.values().length;
        int cells = (accepted.size() + rejected.size() + 1) * tiers;
        assertTrue(cells >= 30,
                "the falsification matrix must cover at least 30 tier/multiplier cells but was "
                        + cells);
    }
}
