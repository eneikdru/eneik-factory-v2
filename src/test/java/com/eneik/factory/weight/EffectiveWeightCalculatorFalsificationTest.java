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
 * <p>This suite does not try to confirm that the calculator works. It tries to
 * break it: extreme multipliers, malformed multipliers, and the exact ceiling
 * boundary for every tier. A green run here is a failed attempt at
 * falsification, not a proof of correctness.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /** The full adversarial multiplier matrix from the acceptance criteria. */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d);
    }

    @ParameterizedTest(name = "T1 with multiplier {0} never exceeds 1.5")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 hard ceiling holds for every accepted multiplier")
    void t1NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);
        assertTrue(result <= 1.5d,
                "T1 effective weight must never exceed 1.5, got " + result + " for multiplier " + multiplier);
        assertTrue(result >= 0.0d, "T1 effective weight must never be negative, got " + result);
    }

    @ParameterizedTest(name = "T2 with multiplier {0} never exceeds 4.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 ceiling holds for every accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);
        assertTrue(result <= 4.0d,
                "T2 effective weight must never exceed 4.0, got " + result + " for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 with multiplier {0} never exceeds 8.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 ceiling holds for every accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);
        assertTrue(result <= 8.0d,
                "T3 effective weight must never exceed 8.0, got " + result + " for multiplier " + multiplier);
    }

    @Test
    @DisplayName("T1 at the exact boundary multiplier 1.5 equals the ceiling")
    void t1BoundaryIsExact() {
        assertEquals(1.5d, calculator.compute(Tier.T1, 1.5d), 0.0d,
                "T1 base 1.0 * 1.5 must land exactly on the 1.5 ceiling");
    }

    @Test
    @DisplayName("T1 above the boundary is clamped, not extrapolated")
    void t1AboveBoundaryIsClamped() {
        assertEquals(1.5d, calculator.compute(Tier.T1, 1.5000001d), 0.0d);
        assertEquals(1.5d, calculator.compute(Tier.T1, 1_000_000.0d), 0.0d);
    }

    @Test
    @DisplayName("Tier order T3 > T2 > T1 holds at multiplier 1.0")
    void tierOrderHoldsAtUnitMultiplier() {
        double t1 = calculator.compute(Tier.T1, 1.0d);
        double t2 = calculator.compute(Tier.T2, 1.0d);
        double t3 = calculator.compute(Tier.T3, 1.0d);
        assertTrue(t3 > t2, "T3 (" + t3 + ") must exceed T2 (" + t2 + ")");
        assertTrue(t2 > t1, "T2 (" + t2 + ") must exceed T1 (" + t1 + ")");
    }

    @Test
    @DisplayName("Tier order T3 > T2 > T1 holds at the maximum accepted multiplier")
    void tierOrderHoldsAtExtremeMultiplier() {
        double t1 = calculator.compute(Tier.T1, 1_000_000.0d);
        double t2 = calculator.compute(Tier.T2, 1_000_000.0d);
        double t3 = calculator.compute(Tier.T3, 1_000_000.0d);
        assertTrue(t3 > t2, "T3 (" + t3 + ") must exceed T2 (" + t2 + ") even when clamped");
        assertTrue(t2 > t1, "T2 (" + t2 + ") must exceed T1 (" + t1 + ") even when clamped");
    }

    @Test
    @DisplayName("Negative multiplier is rejected with a coded validation error")
    void negativeMultiplierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, -1.0d));
        assertEquals("multiplier", ex.field());
    }

    @Test
    @DisplayName("NaN multiplier is rejected with a coded validation error")
    void nanMultiplierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, Double.NaN));
        assertEquals("multiplier", ex.field());
    }

    @Test
    @DisplayName("Infinite multiplier is rejected with a coded validation error")
    void infiniteMultiplierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, Double.POSITIVE_INFINITY));
        assertEquals("multiplier", ex.field());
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

    @ParameterizedTest(name = "rejected multiplier {0} never yields a value")
    @ValueSource(doubles = {-1.0d, -0.0001d, -1_000_000.0d})
    @DisplayName("Every negative multiplier is rejected, never clamped to zero")
    void everyNegativeMultiplierIsRejected(double multiplier) {
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T3, multiplier));
    }

    @Test
    @DisplayName("Same inputs produce a bit-identical result")
    void determinism() {
        double first = calculator.compute(Tier.T2, 1.7d);
        double second = calculator.compute(Tier.T2, 1.7d);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));
    }
}
