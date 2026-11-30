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
 * <p>This suite does not try to confirm that the calculator works. It tries to
 * break it: every tier is attacked with a matrix of extreme and malformed
 * multipliers, and the only acceptable outcomes are
 * <ol>
 *   <li>a finite result that never exceeds the tier ceiling, or</li>
 *   <li>a typed {@link WeightValidationException} naming the offending field.</li>
 * </ol>
 *
 * <p>Any third outcome (silent clamp of invalid input, NaN leaking through,
 * a ceiling breach, a non-deterministic result) is a falsification of the
 * contract and fails the build.
 */
class EffectiveWeightCalculatorFalsificationTest {

    /** Tolerance for double comparison of values produced by a single multiply. */
    private static final double EPSILON = 1e-9d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The multiplier matrix from the acceptance criteria, plus the two
     * infinities which are the natural neighbours of the 1e6 extreme.
     *
     * <p>Each row is {label, value}. A null value means "pass null".
     */
    static Stream<Arguments> multiplierMatrix() {
        List<Arguments> rows = new ArrayList<>();
        rows.add(Arguments.of("zero", 0.0d));
        rows.add(Arguments.of("one", 1.0d));
        rows.add(Arguments.of("one-and-a-half", 1.5d));
        rows.add(Arguments.of("two", 2.0d));
        rows.add(Arguments.of("ten", 10.0d));
        rows.add(Arguments.of("one-million", 1_000_000.0d));
        rows.add(Arguments.of("negative", -1.0d));
        rows.add(Arguments.of("negative-large", -1_000_000.0d));
        rows.add(Arguments.of("nan", Double.NaN));
        rows.add(Arguments.of("positive-infinity", Double.POSITIVE_INFINITY));
        rows.add(Arguments.of("negative-infinity", Double.NEGATIVE_INFINITY));
        rows.add(Arguments.of("null", null));
        return rows.stream();
    }

    /** The number of (tier, multiplier) pairs this suite actually executes. */
    static int testedMatrixSize() {
        return Tier.values().length * (int) multiplierMatrix().count();
    }

    private static boolean isRejected(Double multiplier) {
        return multiplier == null
                || multiplier.isNaN()
                || multiplier.isInfinite()
                || multiplier < 0.0d;
    }

    @ParameterizedTest(name = "T1 with multiplier {0} never exceeds 1.5")
    @MethodSource("multiplierMatrix")
    @DisplayName("T1 hard ceiling holds for every multiplier in the matrix")
    void t1NeverExceedsHardCeiling(String label, Double multiplier) {
        assertTierCeilingHolds(Tier.T1, multiplier, 1.5d);
    }

    @ParameterizedTest(name = "T2 with multiplier {0} never exceeds 4.0")
    @MethodSource("multiplierMatrix")
    @DisplayName("T2 ceiling holds for every multiplier in the matrix")
    void t2NeverExceedsCeiling(String label, Double multiplier) {
        assertTierCeilingHolds(Tier.T2, multiplier, 4.0d);
    }

    @ParameterizedTest(name = "T3 with multiplier {0} never exceeds 8.0")
    @MethodSource("multiplierMatrix")
    @DisplayName("T3 ceiling holds for every multiplier in the matrix")
    void t3NeverExceedsCeiling(String label, Double multiplier) {
        assertTierCeilingHolds(Tier.T3, multiplier, 8.0d);
    }

    /**
     * The shared falsification body: accepted values must be finite and at or
     * below the ceiling; rejected values must raise the typed error.
     */
    private void assertTierCeilingHolds(Tier tier, Double multiplier, double expectedCeiling) {
        if (isRejected(multiplier)) {
            WeightValidationException error = assertThrows(
                    WeightValidationException.class,
                    () -> calculator.compute(tier, multiplier),
                    () -> tier + " accepted an invalid multiplier: " + multiplier);
            assertEquals("multiplier", error.field(),
                    "validation error must name the multiplier field");
            return;
        }

        double result = calculator.compute(tier, multiplier);
        assertTrue(Double.isFinite(result),
                () -> tier + " produced a non-finite weight for multiplier " + multiplier);
        assertTrue(result <= expectedCeiling + EPSILON,
                () -> tier + " breached its ceiling: " + result + " > " + expectedCeiling);
        assertTrue(result >= 0.0d,
                () -> tier + " produced a negative weight: " + result);
    }

    @Test
    @DisplayName("T1 is clamped exactly at 1.5 for any multiplier above 1.5")
    void t1ClampsExactlyAtCeiling() {
        for (double multiplier : new double[] {1.5d, 2.0d, 10.0d, 1_000_000.0d}) {
            double result = calculator.compute(Tier.T1, multiplier);
            assertEquals(1.5d, result, EPSILON,
                    "T1 must clamp exactly at 1.5 for multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("T2 and T3 clamp exactly at their ceilings for extreme multipliers")
    void higherTiersClampExactlyAtCeiling() {
        assertEquals(4.0d, calculator.compute(Tier.T2, 1_000_000.0d), EPSILON);
        assertEquals(8.0d, calculator.compute(Tier.T3, 1_000_000.0d), EPSILON);
    }

    @Test
    @DisplayName("Tier order T3 > T2 > T1 holds at every accepted multiplier")
    void tierOrderHoldsAcrossMatrix() {
        for (double multiplier : new double[] {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d}) {
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);
            assertTrue(t3 >= t2,
                    () -> "T3 < T2 at multiplier " + multiplier + ": " + t3 + " < " + t2);
            assertTrue(t2 >= t1,
                    () -> "T2 < T1 at multiplier " + multiplier + ": " + t2 + " < " + t1);
        }
    }

    @Test
    @DisplayName("A null tier is rejected with a typed error naming the tier field")
    void nullTierIsRejected() {
        WeightValidationException error = assertThrows(
                WeightValidationException.class,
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
                        () -> tier + " is not deterministic at multiplier " + multiplier);
            }
        }
    }

    @Test
    @DisplayName("The tested matrix is non-trivial and its size is reported")
    void matrixSizeIsReported() {
        int size = testedMatrixSize();
        assertTrue(size >= 36,
                "falsification matrix must cover at least 3 tiers x 12 multipliers, was " + size);
        System.out.println("EffectiveWeightCalculator falsification matrix size: " + size
                + " (tiers x multipliers)");
    }
}
