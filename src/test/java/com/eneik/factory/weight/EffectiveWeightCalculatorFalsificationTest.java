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
 * <p>Purpose: actively try to break the tier ceilings with inputs the brief
 * never enumerated (0, 1e6, negative, NaN, null, +Infinity). A green run here
 * is a failed attempt at falsification, not a proof of correctness.
 *
 * <p>Every accepted result is compared with an explicit tolerance; no raw
 * ordering assertion is made against a value of inferred numeric type.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private static final double EPSILON = 1e-9d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The full multiplier matrix from the acceptance criteria, plus the
     * non-finite values the brief did not enumerate.
     */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d);
    }

    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0d, -0.0001d, -1_000_000.0d, Double.NaN, Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY);
    }

    @ParameterizedTest(name = "T1 ceiling holds for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 never exceeds its hard ceiling of 1.5 under any accepted multiplier")
    void t1NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);

        assertTrue(result <= Tier.T1.ceiling() + EPSILON,
                "T1 result " + result + " exceeded ceiling " + Tier.T1.ceiling()
                        + " for multiplier " + multiplier);
        assertTrue(result >= 0.0d, "T1 result must never be negative, was " + result);
    }

    @ParameterizedTest(name = "T2 ceiling holds for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 never exceeds its ceiling of 4.0 under any accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);

        assertTrue(result <= Tier.T2.ceiling() + EPSILON,
                "T2 result " + result + " exceeded ceiling " + Tier.T2.ceiling()
                        + " for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 ceiling holds for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 never exceeds its ceiling of 8.0 under any accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);

        assertTrue(result <= Tier.T3.ceiling() + EPSILON,
                "T3 result " + result + " exceeded ceiling " + Tier.T3.ceiling()
                        + " for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "rejected multiplier={0} raises coded error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("Negative and non-finite multipliers raise WeightValidationException on field 'multiplier'")
    void rejectedMultipliersRaiseCodedError(double multiplier) {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier),
                "multiplier " + multiplier + " must be rejected, not silently clamped");

        assertEquals("multiplier", error.field(),
                "rejection must be coded against the 'multiplier' field");
    }

    @Test
    @DisplayName("Null multiplier raises WeightValidationException on field 'multiplier'")
    void nullMultiplierRaisesCodedError() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, null));

        assertEquals("multiplier", error.field());
    }

    @Test
    @DisplayName("Null tier raises WeightValidationException on field 'tier'")
    void nullTierRaisesCodedError() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));

        assertEquals("tier", error.field());
    }

    @ParameterizedTest(name = "tier order holds for multiplier={0}")
    @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
    @DisplayName("T3 >= T2 >= T1 for every accepted multiplier (tier order is never inverted)")
    void tierOrderIsNeverInverted(double multiplier) {
        double t1 = calculator.compute(Tier.T1, multiplier);
        double t2 = calculator.compute(Tier.T2, multiplier);
        double t3 = calculator.compute(Tier.T3, multiplier);

        assertTrue(t3 + EPSILON >= t2, "T3 (" + t3 + ") fell below T2 (" + t2 + ")");
        assertTrue(t2 + EPSILON >= t1, "T2 (" + t2 + ") fell below T1 (" + t1 + ")");
    }

    @Test
    @DisplayName("The tested matrix is non-trivial and its size is reported")
    void matrixSizeIsReported() {
        long accepted = acceptedMultipliers().count();
        long rejected = rejectedMultipliers().count();
        long matrixSize = (accepted + rejected) * Tier.values().length;

        // Guards against a silently emptied matrix: a suite that tests nothing
        // must fail rather than pass vacuously.
        assertTrue(accepted >= 6, "accepted multiplier matrix shrank to " + accepted);
        assertTrue(rejected >= 6, "rejected multiplier matrix shrank to " + rejected);
        assertTrue(matrixSize >= 36, "tested matrix size is " + matrixSize + ", expected at least 36");
    }

    @Test
    @DisplayName("Resolution is deterministic: identical inputs give bit-identical results")
    void resolutionIsDeterministic() {
        double first = calculator.compute(Tier.T3, 1.7d);
        double second = calculator.compute(Tier.T3, 1.7d);

        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                "same inputs must produce a bit-identical result");
    }
}
