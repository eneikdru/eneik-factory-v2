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
 * <p>This suite does not try to confirm that the calculator works on the
 * inputs the brief enumerated. It actively attacks the calculator with
 * extreme and malformed multipliers and asserts the two invariants that must
 * survive every attack:</p>
 *
 * <ol>
 *   <li>no accepted result ever exceeds the tier ceiling
 *       (T1 = 1.5, T2 = 4.0, T3 = 8.0);</li>
 *   <li>every rejected value produces the typed
 *       {@link WeightValidationException} with the offending field named.</li>
 * </ol>
 *
 * <p>Determinism: no randomness, no clock, no I/O. The same inputs always
 * produce bit-identical results, so a failure here is a real defect and never
 * a flake.</p>
 */
class EffectiveWeightFalsificationTest {

    private static final double TOLERANCE = 1e-12d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The falsification matrix. Deliberately includes values the brief never
     * enumerated: zero, fractional, huge, negative, NaN, null and infinities.
     */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d, Double.MAX_VALUE);
    }

    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0d, -0.0001d, -1_000_000.0d, Double.NaN,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY);
    }

    // ------------------------------------------------------------------
    // T1: hard ceiling 1.5 under ANY accepted multiplier
    // ------------------------------------------------------------------

    @ParameterizedTest(name = "T1 with multiplier {0} never exceeds 1.5")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 hard ceiling holds for every accepted multiplier")
    void t1NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);
        assertTrue(result <= Tier.T1.ceiling() + TOLERANCE,
                () -> "T1 result " + result + " exceeded ceiling " + Tier.T1.ceiling()
                        + " for multiplier " + multiplier);
        assertTrue(result >= 0.0d, () -> "T1 result must be non-negative, was " + result);
    }

    @Test
    @DisplayName("T1 ceiling is exactly 1.5 and is reached at multiplier 1.5")
    void t1CeilingIsExact() {
        assertEquals(1.5d, Tier.T1.ceiling(), TOLERANCE);
        assertEquals(1.5d, calculator.compute(Tier.T1, 1.5d), TOLERANCE);
        assertEquals(1.5d, calculator.compute(Tier.T1, 1_000_000.0d), TOLERANCE);
    }

    // ------------------------------------------------------------------
    // T2 / T3: ceilings 4.0 and 8.0 under the same matrix
    // ------------------------------------------------------------------

    @ParameterizedTest(name = "T2 with multiplier {0} never exceeds 4.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 ceiling holds for every accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);
        assertTrue(result <= Tier.T2.ceiling() + TOLERANCE,
                () -> "T2 result " + result + " exceeded ceiling " + Tier.T2.ceiling()
                        + " for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 with multiplier {0} never exceeds 8.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 ceiling holds for every accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);
        assertTrue(result <= Tier.T3.ceiling() + TOLERANCE,
                () -> "T3 result " + result + " exceeded ceiling " + Tier.T3.ceiling()
                        + " for multiplier " + multiplier);
    }

    @Test
    @DisplayName("Tier order T3 > T2 > T1 holds at the ceiling")
    void tierOrderHoldsAtCeiling() {
        double t1 = calculator.compute(Tier.T1, 1_000_000.0d);
        double t2 = calculator.compute(Tier.T2, 1_000_000.0d);
        double t3 = calculator.compute(Tier.T3, 1_000_000.0d);
        assertTrue(t3 > t2, () -> "T3 (" + t3 + ") must exceed T2 (" + t2 + ")");
        assertTrue(t2 > t1, () -> "T2 (" + t2 + ") must exceed T1 (" + t1 + ")");
    }

    // ------------------------------------------------------------------
    // Rejected values: coded validation error, never a silent clamp
    // ------------------------------------------------------------------

    @ParameterizedTest(name = "multiplier {0} is rejected with a coded error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("Malformed multipliers raise WeightValidationException on the multiplier field")
    void malformedMultipliersAreRejected(double multiplier) {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier),
                () -> "multiplier " + multiplier + " must be rejected, not clamped");
        assertEquals("multiplier", ex.field(),
                () -> "rejection must name the multiplier field, was " + ex.field());
    }

    @Test
    @DisplayName("Null multiplier is rejected with a coded error")
    void nullMultiplierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, null));
        assertEquals("multiplier", ex.field());
    }

    @Test
    @DisplayName("Null tier is rejected with a coded error")
    void nullTierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", ex.field());
    }

    // ------------------------------------------------------------------
    // Determinism: same inputs, bit-identical results
    // ------------------------------------------------------------------

    @ParameterizedTest(name = "multiplier {0} is deterministic")
    @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
    @DisplayName("Repeated computation yields bit-identical results")
    void computationIsDeterministic(double multiplier) {
        double first = calculator.compute(Tier.T2, multiplier);
        double second = calculator.compute(Tier.T2, multiplier);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));
    }
}
