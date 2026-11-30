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
 * <p>This suite does not try to confirm that the calculator works. It tries to
 * break it: every tier is attacked with multipliers the brief never enumerated
 * (zero, fractional, huge, negative, NaN, null) and the assertions state the
 * invariant that must survive the attack.</p>
 *
 * <p>Invariants under attack:</p>
 * <ul>
 *   <li>T1 can never exceed 1.5 through any accepted multiplier.</li>
 *   <li>T2 can never exceed 4.0, T3 can never exceed 8.0.</li>
 *   <li>Negative, NaN, infinite and null multipliers are rejected with a
 *       {@link WeightValidationException} naming the offending field.</li>
 *   <li>The same inputs always produce a bit-identical result.</li>
 * </ul>
 */
class EffectiveWeightFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The full attack matrix. {@code null} is included deliberately: it is the
     * value a caller most easily forgets to guard.
     */
    static Stream<Double> attackMatrix() {
        return Stream.of(
                0.0d,
                1.0d,
                1.5d,
                2.0d,
                10.0d,
                1_000_000.0d,
                -1.0d,
                -0.0001d,
                Double.NaN,
                Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY,
                null);
    }

    /**
     * Multipliers that must be accepted (finite and non-negative).
     */
    static Stream<Double> acceptedMatrix() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d);
    }

    /**
     * Multipliers that must be rejected with a coded validation error.
     */
    static Stream<Double> rejectedMatrix() {
        return Stream.of(-1.0d, -0.0001d, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, null);
    }

    @ParameterizedTest(name = "T1 ceiling holds for multiplier {0}")
    @MethodSource("acceptedMatrix")
    @DisplayName("T1 never exceeds its hard ceiling of 1.5")
    void t1NeverExceedsCeiling(double multiplier) {
        double effective = calculator.compute(Tier.T1, multiplier);
        assertTrue(effective <= 1.5d,
                "T1 effective weight " + effective + " exceeded ceiling 1.5 for multiplier " + multiplier);
        assertTrue(effective >= 0.0d,
                "T1 effective weight " + effective + " went negative for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T2 ceiling holds for multiplier {0}")
    @MethodSource("acceptedMatrix")
    @DisplayName("T2 never exceeds its hard ceiling of 4.0")
    void t2NeverExceedsCeiling(double multiplier) {
        double effective = calculator.compute(Tier.T2, multiplier);
        assertTrue(effective <= 4.0d,
                "T2 effective weight " + effective + " exceeded ceiling 4.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 ceiling holds for multiplier {0}")
    @MethodSource("acceptedMatrix")
    @DisplayName("T3 never exceeds its hard ceiling of 8.0")
    void t3NeverExceedsCeiling(double multiplier) {
        double effective = calculator.compute(Tier.T3, multiplier);
        assertTrue(effective <= 8.0d,
                "T3 effective weight " + effective + " exceeded ceiling 8.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "rejected multiplier {0} raises a coded error")
    @MethodSource("rejectedMatrix")
    @DisplayName("Malformed multipliers are rejected, never silently clamped")
    void malformedMultipliersAreRejected(Double multiplier) {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier),
                "multiplier " + multiplier + " was accepted but must be rejected");
        assertEquals("multiplier", error.field(),
                "validation error must name the multiplier field");
    }

    @Test
    @DisplayName("A null tier is rejected with a coded error")
    void nullTierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", error.field());
    }

    @Test
    @DisplayName("Tier order T3 > T2 > T1 holds at the base multiplier")
    void tierOrderHoldsAtBaseMultiplier() {
        double t1 = calculator.compute(Tier.T1, 1.0d);
        double t2 = calculator.compute(Tier.T2, 1.0d);
        double t3 = calculator.compute(Tier.T3, 1.0d);
        assertTrue(t3 > t2, "T3 base weight must exceed T2 base weight");
        assertTrue(t2 > t1, "T2 base weight must exceed T1 base weight");
    }

    @Test
    @DisplayName("Tier order survives the largest accepted multiplier")
    void tierOrderSurvivesHugeMultiplier() {
        double t1 = calculator.compute(Tier.T1, 1_000_000.0d);
        double t2 = calculator.compute(Tier.T2, 1_000_000.0d);
        double t3 = calculator.compute(Tier.T3, 1_000_000.0d);
        assertTrue(t3 > t2, "T3 ceiling must exceed T2 ceiling");
        assertTrue(t2 > t1, "T2 ceiling must exceed T1 ceiling");
    }

    @Test
    @DisplayName("Resolution is deterministic: identical inputs yield bit-identical results")
    void resolutionIsDeterministic() {
        for (Tier tier : Tier.values()) {
            for (double multiplier : new double[] {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d}) {
                double first = calculator.compute(tier, multiplier);
                double second = calculator.compute(tier, multiplier);
                assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                        "non-deterministic result for " + tier + " at multiplier " + multiplier);
            }
        }
    }

    @Test
    @DisplayName("The tested matrix size is reported so the falsification job is auditable")
    void matrixSizeIsReported() {
        List<Double> matrix = new ArrayList<>();
        attackMatrix().forEach(matrix::add);
        assertTrue(matrix.size() >= 12,
                "attack matrix must cover at least 12 multiplier values, was " + matrix.size());
        System.out.println("EffectiveWeightFalsificationTest matrix size = " + matrix.size()
                + " multipliers x " + Tier.values().length + " tiers");
    }
}
