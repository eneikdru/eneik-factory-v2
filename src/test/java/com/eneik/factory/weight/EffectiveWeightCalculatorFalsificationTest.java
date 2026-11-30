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
 * <p>Popper (BARCAN-TAG-06): the purpose of this suite is not to confirm that
 * the calculator works, but to actively search for an input that breaks the
 * tier ceilings. The matrix deliberately contains values the original brief
 * never enumerated: zero, fractional, huge, negative, NaN, null and the two
 * infinities.
 *
 * <p>Tarski: a PASS here is true only if the ceiling condition actually held
 * in this run, so every accepted value is asserted against the ceiling of the
 * tier it was resolved for, and every rejected value is asserted to raise the
 * coded {@link WeightValidationException} on the {@code multiplier} field.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The accepted half of the matrix: finite, non-negative multipliers.
     * Includes 0, 1, 1.5, 2, 10 and 1e6 as required by the acceptance criteria.
     */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(
                0.0d,
                1.0d,
                1.5d,
                2.0d,
                10.0d,
                1_000_000.0d,
                Double.MIN_VALUE,
                Double.MAX_VALUE);
    }

    /**
     * The rejected half of the matrix: negative, NaN, null and infinities.
     * A null entry is represented by the sentinel {@link #NULL_MULTIPLIER} so
     * the parameterised source can stay a plain {@code Stream<Double>}.
     */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(
                -1.0d,
                -0.0001d,
                -1_000_000.0d,
                Double.NaN,
                Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY,
                NULL_MULTIPLIER);
    }

    /** Sentinel that the test body translates back into a real {@code null}. */
    private static final Double NULL_MULTIPLIER = Double.valueOf(-42.4242d);

    private static Double materialise(Double candidate) {
        return candidate == NULL_MULTIPLIER ? null : candidate;
    }

    // ------------------------------------------------------------------
    // T1: the hard ceiling of 1.5 must hold for every accepted multiplier.
    // ------------------------------------------------------------------

    @ParameterizedTest(name = "T1 with multiplier {0} never exceeds 1.5")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 hard ceiling 1.5 holds for the full accepted matrix")
    void t1NeverExceedsCeiling(Double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);

        assertTrue(result <= Tier.T1.ceiling(),
                "T1 result " + result + " exceeded hard ceiling " + Tier.T1.ceiling()
                        + " for multiplier " + multiplier);
        assertTrue(result <= 1.5d,
                "T1 result " + result + " exceeded the literal 1.5 ceiling");
        assertTrue(result >= 0.0d,
                "T1 result " + result + " was negative for multiplier " + multiplier);
    }

    @Test
    @DisplayName("T1 saturates exactly at 1.5 for a multiplier that would overshoot")
    void t1SaturatesAtCeiling() {
        assertEquals(1.5d, calculator.compute(Tier.T1, 2.0d), 0.0d);
        assertEquals(1.5d, calculator.compute(Tier.T1, 10.0d), 0.0d);
        assertEquals(1.5d, calculator.compute(Tier.T1, 1_000_000.0d), 0.0d);
        assertEquals(1.5d, calculator.compute(Tier.T1, Double.MAX_VALUE), 0.0d);
    }

    @Test
    @DisplayName("T1 at multiplier 1.0 is the base weight, not the ceiling")
    void t1AtUnitMultiplierIsBaseWeight() {
        assertEquals(1.0d, calculator.compute(Tier.T1, 1.0d), 0.0d);
    }

    @Test
    @DisplayName("T1 at multiplier 0 is exactly zero")
    void t1AtZeroMultiplierIsZero() {
        assertEquals(0.0d, calculator.compute(Tier.T1, 0.0d), 0.0d);
    }

    // ------------------------------------------------------------------
    // T2 and T3: ceilings of 4.0 and 8.0 must hold for the same matrix.
    // ------------------------------------------------------------------

    @ParameterizedTest(name = "T2 with multiplier {0} never exceeds 4.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 ceiling 4.0 holds for the full accepted matrix")
    void t2NeverExceedsCeiling(Double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);

        assertTrue(result <= Tier.T2.ceiling(),
                "T2 result " + result + " exceeded ceiling " + Tier.T2.ceiling()
                        + " for multiplier " + multiplier);
        assertTrue(result <= 4.0d,
                "T2 result " + result + " exceeded the literal 4.0 ceiling");
    }

    @ParameterizedTest(name = "T3 with multiplier {0} never exceeds 8.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 ceiling 8.0 holds for the full accepted matrix")
    void t3NeverExceedsCeiling(Double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);

        assertTrue(result <= Tier.T3.ceiling(),
                "T3 result " + result + " exceeded ceiling " + Tier.T3.ceiling()
                        + " for multiplier " + multiplier);
        assertTrue(result <= 8.0d,
                "T3 result " + result + " exceeded the literal 8.0 ceiling");
    }

    @Test
    @DisplayName("T2 and T3 saturate exactly at their ceilings")
    void t2AndT3SaturateAtCeilings() {
        assertEquals(4.0d, calculator.compute(Tier.T2, 10.0d), 0.0d);
        assertEquals(4.0d, calculator.compute(Tier.T2, 1_000_000.0d), 0.0d);
        assertEquals(8.0d, calculator.compute(Tier.T3, 10.0d), 0.0d);
        assertEquals(8.0d, calculator.compute(Tier.T3, 1_000_000.0d), 0.0d);
    }

    // ------------------------------------------------------------------
    // Tier order: T3 >> T2 >> T1 must survive the whole accepted matrix.
    // ------------------------------------------------------------------

    @ParameterizedTest(name = "tier order T3 >= T2 >= T1 at multiplier {0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("Tier order is preserved for every accepted multiplier")
    void tierOrderIsPreserved(Double multiplier) {
        double t1 = calculator.compute(Tier.T1, multiplier);
        double t2 = calculator.compute(Tier.T2, multiplier);
        double t3 = calculator.compute(Tier.T3, multiplier);

        assertTrue(t3 >= t2,
                "T3 (" + t3 + ") fell below T2 (" + t2 + ") at multiplier " + multiplier);
        assertTrue(t2 >= t1,
                "T2 (" + t2 + ") fell below T1 (" + t1 + ") at multiplier " + multiplier);
    }

    // ------------------------------------------------------------------
    // Rejected half of the matrix: every value must raise the coded error.
    // ------------------------------------------------------------------

    @ParameterizedTest(name = "rejected multiplier {0} raises WeightValidationException")
    @MethodSource("rejectedMultipliers")
    @DisplayName("Negative, NaN, infinite and null multipliers are rejected with the coded error")
    void rejectedMultipliersRaiseCodedError(Double candidate) {
        Double multiplier = materialise(candidate);

        WeightValidationException error = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier),
                "multiplier " + multiplier + " was silently accepted");

        assertEquals("multiplier", error.field(),
                "rejection for " + multiplier + " was coded against the wrong field");
    }

    @ParameterizedTest(name = "rejected multiplier {0} is rejected for T2 and T3 too")
    @MethodSource("rejectedMultipliers")
    @DisplayName("Rejection is tier-independent")
    void rejectedMultipliersAreRejectedForEveryTier(Double candidate) {
        Double multiplier = materialise(candidate);

        for (Tier tier : Tier.values()) {
            WeightValidationException error = assertThrows(
                    WeightValidationException.class,
                    () -> calculator.compute(tier, multiplier),
                    "multiplier " + multiplier + " was silently accepted for " + tier);
            assertEquals("multiplier", error.field());
        }
    }

    @Test
    @DisplayName("A null tier is rejected with the coded error on the tier field")
    void nullTierIsRejected() {
        WeightValidationException error = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));

        assertEquals("tier", error.field());
    }

    // ------------------------------------------------------------------
    // Determinism: the same inputs must produce a bit-identical result.
    // ------------------------------------------------------------------

    @ParameterizedTest(name = "determinism at multiplier {0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("Repeated resolution is bit-identical")
    void resolutionIsDeterministic(Double multiplier) {
        for (Tier tier : Tier.values()) {
            double first = calculator.compute(tier, multiplier);
            double second = calculator.compute(tier, multiplier);
            assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                    "non-deterministic result for " + tier + " at multiplier " + multiplier);
        }
    }

    // ------------------------------------------------------------------
    // Matrix size: the report must state how many cases were attacked.
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The falsification matrix has the expected size")
    void matrixSizeIsReported() {
        long accepted = acceptedMultipliers().count();
        long rejected = rejectedMultipliers().count();
        long total = accepted + rejected;

        // 8 accepted + 7 rejected = 15 distinct multiplier values, each applied
        // to 3 tiers, plus the null-tier case.
        assertEquals(15L, total, "falsification matrix size changed unexpectedly");
        assertEquals(45L, total * Tier.values().length,
                "tier x multiplier cross product size changed unexpectedly");
    }
}
