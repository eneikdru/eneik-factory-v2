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
 * <p>This suite does not try to confirm that the resolver works. It tries to
 * break it: extreme multipliers, boundary multipliers, and malformed values
 * that the original brief never enumerated. A green run here is a failed
 * attempt at falsification, not a proof of correctness.
 *
 * <p>Matrix under test (per Acceptance Criteria):
 * 0, 1, 1.5, 2, 10, 1e6, negative, NaN, null.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /** Accepted (finite, non-negative) multipliers from the required matrix. */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d);
    }

    /** Rejected multipliers from the required matrix. */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0d, -0.0001d, Double.NaN,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY);
    }

    // ------------------------------------------------------------------
    // T1 hard ceiling: never above 1.5 under any accepted multiplier.
    // ------------------------------------------------------------------

    @ParameterizedTest(name = "T1 with multiplier {0} stays at or below 1.5")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 hard ceiling is never exceeded")
    void t1NeverExceedsHardCeiling(double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);
        assertTrue(result <= 1.5d,
                "T1 effective weight must never exceed 1.5 but was " + result
                        + " for multiplier " + multiplier);
        assertTrue(result >= 0.0d,
                "T1 effective weight must never be negative but was " + result);
    }

    @Test
    @DisplayName("T1 at multiplier 1.0 equals its base weight")
    void t1AtUnitMultiplierEqualsBase() {
        assertEquals(1.0d, calculator.compute(Tier.T1, 1.0d), 0.0d);
    }

    @Test
    @DisplayName("T1 at multiplier 1.5 equals its ceiling exactly")
    void t1AtBoundaryMultiplierEqualsCeiling() {
        assertEquals(1.5d, calculator.compute(Tier.T1, 1.5d), 0.0d);
    }

    @Test
    @DisplayName("T1 at multiplier 2.0 is clamped to 1.5, not 2.0")
    void t1AtDoubleMultiplierIsClamped() {
        assertEquals(1.5d, calculator.compute(Tier.T1, 2.0d), 0.0d);
    }

    @Test
    @DisplayName("T1 at multiplier 1e6 is clamped to 1.5")
    void t1AtHugeMultiplierIsClamped() {
        assertEquals(1.5d, calculator.compute(Tier.T1, 1_000_000.0d), 0.0d);
    }

    @Test
    @DisplayName("T1 at multiplier 0 is exactly 0")
    void t1AtZeroMultiplierIsZero() {
        assertEquals(0.0d, calculator.compute(Tier.T1, 0.0d), 0.0d);
    }

    // ------------------------------------------------------------------
    // T2 ceiling: never above 4.0.
    // ------------------------------------------------------------------

    @ParameterizedTest(name = "T2 with multiplier {0} stays at or below 4.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 ceiling is never exceeded")
    void t2NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);
        assertTrue(result <= 4.0d,
                "T2 effective weight must never exceed 4.0 but was " + result
                        + " for multiplier " + multiplier);
        assertTrue(result >= 0.0d,
                "T2 effective weight must never be negative but was " + result);
    }

    @Test
    @DisplayName("T2 at multiplier 2.0 is clamped to 4.0")
    void t2AtDoubleMultiplierIsClamped() {
        assertEquals(4.0d, calculator.compute(Tier.T2, 2.0d), 0.0d);
    }

    @Test
    @DisplayName("T2 at multiplier 1e6 is clamped to 4.0")
    void t2AtHugeMultiplierIsClamped() {
        assertEquals(4.0d, calculator.compute(Tier.T2, 1_000_000.0d), 0.0d);
    }

    // ------------------------------------------------------------------
    // T3 ceiling: never above 8.0.
    // ------------------------------------------------------------------

    @ParameterizedTest(name = "T3 with multiplier {0} stays at or below 8.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 ceiling is never exceeded")
    void t3NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);
        assertTrue(result <= 8.0d,
                "T3 effective weight must never exceed 8.0 but was " + result
                        + " for multiplier " + multiplier);
        assertTrue(result >= 0.0d,
                "T3 effective weight must never be negative but was " + result);
    }

    @Test
    @DisplayName("T3 at multiplier 2.0 is clamped to 8.0")
    void t3AtDoubleMultiplierIsClamped() {
        assertEquals(8.0d, calculator.compute(Tier.T3, 2.0d), 0.0d);
    }

    @Test
    @DisplayName("T3 at multiplier 1e6 is clamped to 8.0")
    void t3AtHugeMultiplierIsClamped() {
        assertEquals(8.0d, calculator.compute(Tier.T3, 1_000_000.0d), 0.0d);
    }

    // ------------------------------------------------------------------
    // Rejected inputs: every malformed value produces the coded error.
    // ------------------------------------------------------------------

    @ParameterizedTest(name = "multiplier {0} is rejected with a coded validation error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("Malformed multipliers raise WeightValidationException on the multiplier field")
    void malformedMultipliersAreRejected(double multiplier) {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier),
                "multiplier " + multiplier + " must be rejected, not silently clamped");
        assertEquals("multiplier", ex.field(),
                "rejection must name the multiplier field");
    }

    @Test
    @DisplayName("Null multiplier is rejected with a coded validation error")
    void nullMultiplierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, null));
        assertEquals("multiplier", ex.field());
    }

    @Test
    @DisplayName("Null tier is rejected with a coded validation error")
    void nullTierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", ex.field());
    }

    @ParameterizedTest(name = "T{0} rejects negative multiplier")
    @ValueSource(strings = {"T1", "T2", "T3"})
    @DisplayName("Negative multiplier is rejected for every tier")
    void negativeMultiplierRejectedForEveryTier(String tierName) {
        Tier tier = Tier.valueOf(tierName);
        assertThrows(WeightValidationException.class,
                () -> calculator.compute(tier, -1.0d));
    }

    // ------------------------------------------------------------------
    // Tier ordering: T3 >> T2 >> T1 as a stored fact.
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Tier ceilings preserve T3 >> T2 >> T1 ordering")
    void tierCeilingsPreserveOrdering() {
        assertTrue(Tier.T3.ceiling() > Tier.T2.ceiling(),
                "T3 ceiling must exceed T2 ceiling");
        assertTrue(Tier.T2.ceiling() > Tier.T1.ceiling(),
                "T2 ceiling must exceed T1 ceiling");
    }

    @Test
    @DisplayName("Tier base weights preserve T3 >> T2 >> T1 ordering")
    void tierBaseWeightsPreserveOrdering() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight(),
                "T3 base must exceed T2 base");
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight(),
                "T2 base must exceed T1 base");
    }

    @Test
    @DisplayName("Tier ordering holds under the same accepted multiplier")
    void tierOrderingHoldsUnderSameMultiplier() {
        for (double multiplier : new double[] {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d}) {
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);
            assertTrue(t3 >= t2,
                    "T3 must not fall below T2 at multiplier " + multiplier
                            + " (t3=" + t3 + ", t2=" + t2 + ")");
            assertTrue(t2 >= t1,
                    "T2 must not fall below T1 at multiplier " + multiplier
                            + " (t2=" + t2 + ", t1=" + t1 + ")");
        }
    }

    @Test
    @DisplayName("The tested matrix has the size the report claims")
    void matrixSizeIsReported() {
        long accepted = acceptedMultipliers().count();
        long rejected = rejectedMultipliers().count();
        // 6 accepted + 5 rejected + 1 explicit null = 12 distinct matrix entries.
        assertEquals(6L, accepted, "accepted matrix size");
        assertEquals(5L, rejected, "rejected matrix size");
        assertEquals(12L, accepted + rejected + 1L, "total matrix size");
    }
}
