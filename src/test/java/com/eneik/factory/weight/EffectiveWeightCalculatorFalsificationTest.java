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
 * <p>Purpose (BARCAN-TAG-06, Popper D008): actively try to break the ceiling
 * guarantee with inputs the brief never enumerated. A passing run here is a
 * failed attempt at falsification, not a proof of correctness.
 *
 * <p>Determinism: every input is a literal constant. No random source, no
 * clock, no generated id feeds any assertion, so the outcome is reproducible
 * on every commit.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private static final double TOLERANCE = 1e-12d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The accepted multiplier matrix. Deliberately includes values the brief
     * never named: 0, fractional, huge, and the exact ceiling-crossing points.
     */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(
                0.0d,
                1.0d,
                1.5d,
                2.0d,
                10.0d,
                1_000_000.0d,
                Double.MAX_VALUE,
                0.5d,
                1.4999d,
                1.5001d);
    }

    /**
     * The rejected multiplier matrix: negative, NaN, null and infinities.
     */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(
                -0.0001d,
                -1.0d,
                -1_000_000.0d,
                Double.NaN,
                Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY,
                null);
    }

    @Test
    @DisplayName("matrix size is reported so the blocking CI job can state it")
    void matrixSizeIsKnown() {
        long accepted = acceptedMultipliers().count();
        long rejected = rejectedMultipliers().count();
        long tiers = Tier.values().length;
        // 10 accepted x 3 tiers + 7 rejected x 3 tiers = 51 falsification cases.
        assertEquals(10L, accepted, "accepted multiplier matrix size changed");
        assertEquals(7L, rejected, "rejected multiplier matrix size changed");
        assertEquals(3L, tiers, "tier count changed");
        assertEquals(51L, (accepted + rejected) * tiers,
                "total falsification matrix size changed");
    }

    @ParameterizedTest(name = "T1 ceiling holds for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 never exceeds its hard ceiling of 1.5 under any accepted multiplier")
    void t1NeverExceedsCeiling(Double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);

        assertTrue(result <= Tier.T1.ceiling() + TOLERANCE,
                "T1 exceeded its ceiling for multiplier=" + multiplier + ": " + result);
        assertTrue(result <= 1.5d + TOLERANCE,
                "T1 exceeded the literal 1.5 ceiling for multiplier=" + multiplier + ": " + result);
        assertTrue(result >= 0.0d,
                "T1 produced a negative weight for multiplier=" + multiplier + ": " + result);
    }

    @ParameterizedTest(name = "T2 ceiling holds for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 never exceeds its ceiling of 4.0 under any accepted multiplier")
    void t2NeverExceedsCeiling(Double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);

        assertTrue(result <= Tier.T2.ceiling() + TOLERANCE,
                "T2 exceeded its ceiling for multiplier=" + multiplier + ": " + result);
        assertTrue(result <= 4.0d + TOLERANCE,
                "T2 exceeded the literal 4.0 ceiling for multiplier=" + multiplier + ": " + result);
    }

    @ParameterizedTest(name = "T3 ceiling holds for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 never exceeds its ceiling of 8.0 under any accepted multiplier")
    void t3NeverExceedsCeiling(Double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);

        assertTrue(result <= Tier.T3.ceiling() + TOLERANCE,
                "T3 exceeded its ceiling for multiplier=" + multiplier + ": " + result);
        assertTrue(result <= 8.0d + TOLERANCE,
                "T3 exceeded the literal 8.0 ceiling for multiplier=" + multiplier + ": " + result);
    }

    @ParameterizedTest(name = "rejected multiplier={0} raises coded validation error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("every rejected multiplier raises WeightValidationException on the multiplier field")
    void rejectedMultipliersRaiseCodedError(Double multiplier) {
        for (Tier tier : Tier.values()) {
            WeightValidationException error = assertThrows(
                    WeightValidationException.class,
                    () -> calculator.compute(tier, multiplier),
                    "expected rejection for tier=" + tier + " multiplier=" + multiplier);
            assertEquals("multiplier", error.field(),
                    "wrong coded field for tier=" + tier + " multiplier=" + multiplier);
        }
    }

    @Test
    @DisplayName("null tier raises a coded validation error on the tier field")
    void nullTierIsRejected() {
        WeightValidationException error = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", error.field());
    }

    @ParameterizedTest(name = "tier order holds for multiplier={0}")
    @ValueSource(doubles = {0.0d, 0.5d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
    @DisplayName("T3 >= T2 >= T1 for every multiplier where the bases are not clamped away")
    void tierOrderIsPreserved(double multiplier) {
        double t1 = calculator.compute(Tier.T1, multiplier);
        double t2 = calculator.compute(Tier.T2, multiplier);
        double t3 = calculator.compute(Tier.T3, multiplier);

        assertTrue(t3 >= t2 - TOLERANCE,
                "T3 below T2 for multiplier=" + multiplier + ": " + t3 + " < " + t2);
        assertTrue(t2 >= t1 - TOLERANCE,
                "T2 below T1 for multiplier=" + multiplier + ": " + t2 + " < " + t1);
    }

    @Test
    @DisplayName("the same inputs always produce a bit-identical result")
    void computationIsDeterministic() {
        List<Double> first = new ArrayList<>();
        List<Double> second = new ArrayList<>();
        for (Tier tier : Tier.values()) {
            for (double multiplier : new double[] {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d}) {
                first.add(calculator.compute(tier, multiplier));
                second.add(calculator.compute(tier, multiplier));
            }
        }
        assertEquals(first, second, "calculator is not deterministic for identical inputs");
    }

    @Test
    @DisplayName("the ceiling is reached exactly at the crossing point and never exceeded beyond it")
    void ceilingIsReachedExactlyAtCrossingPoint() {
        // T1: base 1.0, ceiling 1.5 -> crossing at multiplier 1.5
        assertEquals(1.5d, calculator.compute(Tier.T1, 1.5d), TOLERANCE);
        assertEquals(1.5d, calculator.compute(Tier.T1, 1.5001d), TOLERANCE);
        assertEquals(1.5d, calculator.compute(Tier.T1, 1_000_000.0d), TOLERANCE);

        // T2: base 2.5, ceiling 4.0 -> crossing at multiplier 1.6
        assertEquals(4.0d, calculator.compute(Tier.T2, 1.6d), TOLERANCE);
        assertEquals(4.0d, calculator.compute(Tier.T2, 1_000_000.0d), TOLERANCE);

        // T3: base 5.0, ceiling 8.0 -> crossing at multiplier 1.6
        assertEquals(8.0d, calculator.compute(Tier.T3, 1.6d), TOLERANCE);
        assertEquals(8.0d, calculator.compute(Tier.T3, 1_000_000.0d), TOLERANCE);
    }

    @Test
    @DisplayName("below the crossing point the raw product is returned unclamped")
    void belowCrossingPointRawProductIsReturned() {
        assertEquals(0.0d, calculator.compute(Tier.T1, 0.0d), TOLERANCE);
        assertEquals(1.0d, calculator.compute(Tier.T1, 1.0d), TOLERANCE);
        assertEquals(2.5d, calculator.compute(Tier.T2, 1.0d), TOLERANCE);
        assertEquals(5.0d, calculator.compute(Tier.T3, 1.0d), TOLERANCE);
        assertEquals(0.5d, calculator.compute(Tier.T1, 0.5d), TOLERANCE);
    }
}
