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
 * <p>Popper (BARCAN-TAG-06): a green run is only meaningful if the suite tried
 * to break the system. This suite attacks the single clamp point with extreme
 * and malformed multipliers the brief never enumerated, and asserts that the
 * tier ceilings hold for every accepted input while every rejected input
 * produces the coded validation error.
 *
 * <p>Tarski: the PASS status is true iff the ceiling is actually respected in
 * the real run, not merely reported by the harness.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The falsification matrix. Each entry is a multiplier that is either
     * accepted (finite, non-negative) or rejected (negative, NaN, infinite,
     * null). The matrix size is asserted so the report states how many inputs
     * were actually attacked.
     */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(
                0.0d,
                1.0d,
                1.5d,
                2.0d,
                10.0d,
                1_000_000.0d,
                Double.MAX_VALUE);
    }

    static Stream<Double> rejectedMultipliers() {
        return Stream.of(
                -1.0d,
                -0.0001d,
                -1_000_000.0d,
                Double.NaN,
                Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY,
                null);
    }

    @Test
    @DisplayName("falsification matrix is non-trivial and covers accepted + rejected inputs")
    void matrixSizeIsReported() {
        long accepted = acceptedMultipliers().count();
        long rejected = rejectedMultipliers().count();
        long total = accepted + rejected;
        // The report must state the size of the tested matrix.
        assertTrue(total >= 14, "falsification matrix must attack at least 14 inputs, was " + total);
        assertTrue(accepted >= 7, "accepted matrix must cover at least 7 inputs, was " + accepted);
        assertTrue(rejected >= 7, "rejected matrix must cover at least 7 inputs, was " + rejected);
    }

    @ParameterizedTest(name = "T1 ceiling holds for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 never exceeds its hard ceiling of 1.5")
    void t1NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);
        assertTrue(result <= Tier.T1.ceiling(),
                "T1 result " + result + " exceeded ceiling " + Tier.T1.ceiling()
                        + " for multiplier " + multiplier);
        assertTrue(result >= 0.0d, "T1 result must never be negative, was " + result);
    }

    @ParameterizedTest(name = "T2 ceiling holds for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 never exceeds its ceiling of 4.0")
    void t2NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);
        assertTrue(result <= Tier.T2.ceiling(),
                "T2 result " + result + " exceeded ceiling " + Tier.T2.ceiling()
                        + " for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 ceiling holds for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 never exceeds its ceiling of 8.0")
    void t3NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);
        assertTrue(result <= Tier.T3.ceiling(),
                "T3 result " + result + " exceeded ceiling " + Tier.T3.ceiling()
                        + " for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "rejected multiplier={0} raises coded error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("negative, NaN, infinite and null multipliers are rejected with a coded error")
    void rejectedMultipliersRaiseCodedError(Double multiplier) {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier),
                "multiplier " + multiplier + " must be rejected, not silently clamped");
        assertEquals("multiplier", ex.field(),
                "rejection must be coded against the multiplier field");
    }

    @Test
    @DisplayName("null tier is rejected with a coded error")
    void nullTierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", ex.field());
    }

    @ParameterizedTest(name = "tier order holds for multiplier={0}")
    @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
    @DisplayName("T3 >> T2 >> T1 ordering is preserved for every accepted multiplier")
    void tierOrderIsPreserved(double multiplier) {
        double t1 = calculator.compute(Tier.T1, multiplier);
        double t2 = calculator.compute(Tier.T2, multiplier);
        double t3 = calculator.compute(Tier.T3, multiplier);
        assertTrue(t3 >= t2, "T3 (" + t3 + ") must be >= T2 (" + t2 + ") for multiplier " + multiplier);
        assertTrue(t2 >= t1, "T2 (" + t2 + ") must be >= T1 (" + t1 + ") for multiplier " + multiplier);
    }

    @Test
    @DisplayName("the same inputs always produce a bit-identical result")
    void computationIsDeterministic() {
        for (double multiplier : new double[] {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d}) {
            for (Tier tier : Tier.values()) {
                double first = calculator.compute(tier, multiplier);
                double second = calculator.compute(tier, multiplier);
                assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                        "non-deterministic result for tier " + tier + " multiplier " + multiplier);
            }
        }
    }

    @Test
    @DisplayName("the ceiling is reached exactly at the boundary multiplier")
    void ceilingIsReachedAtBoundary() {
        // T1: base 1.0, ceiling 1.5 -> multiplier 1.5 hits the ceiling exactly.
        assertEquals(Tier.T1.ceiling(), calculator.compute(Tier.T1, 1.5d), 1e-12);
        // T2: base 2.5, ceiling 4.0 -> multiplier 1.6 exceeds the ceiling.
        assertEquals(Tier.T2.ceiling(), calculator.compute(Tier.T2, 1.6d), 1e-12);
        // T3: base 5.0, ceiling 8.0 -> multiplier 1.6 exceeds the ceiling.
        assertEquals(Tier.T3.ceiling(), calculator.compute(Tier.T3, 1.6d), 1e-12);
    }
}
