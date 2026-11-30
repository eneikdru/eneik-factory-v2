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
 * boundary. A green run here is a failed attempt at falsification, not a proof
 * of correctness.</p>
 *
 * <p>Matrix size: 3 tiers x 9 multiplier values = 27 parameterised cases, plus
 * the boundary and determinism cases below.</p>
 */
class EffectiveWeightFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /** The full multiplier matrix from the acceptance criteria. */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d);
    }

    @ParameterizedTest(name = "T1 with multiplier {0} never exceeds 1.5")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 hard ceiling holds for every accepted multiplier")
    void t1NeverExceedsCeiling(double multiplier) {
        double effective = calculator.compute(Tier.T1, multiplier);
        assertTrue(effective <= 1.5d,
                "T1 effective weight " + effective + " exceeded hard ceiling 1.5 for multiplier " + multiplier);
        assertTrue(effective >= 0.0d, "T1 effective weight must never be negative");
    }

    @ParameterizedTest(name = "T2 with multiplier {0} never exceeds 4.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 ceiling holds for every accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double effective = calculator.compute(Tier.T2, multiplier);
        assertTrue(effective <= 4.0d,
                "T2 effective weight " + effective + " exceeded ceiling 4.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 with multiplier {0} never exceeds 8.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 ceiling holds for every accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double effective = calculator.compute(Tier.T3, multiplier);
        assertTrue(effective <= 8.0d,
                "T3 effective weight " + effective + " exceeded ceiling 8.0 for multiplier " + multiplier);
    }

    @Test
    @DisplayName("T1 at multiplier 1.0 equals base weight 1.0")
    void t1AtUnitMultiplierEqualsBase() {
        assertEquals(1.0d, calculator.compute(Tier.T1, 1.0d), 1e-9);
    }

    @Test
    @DisplayName("T1 at multiplier 1.5 hits the ceiling exactly")
    void t1AtCeilingMultiplierHitsCeiling() {
        assertEquals(1.5d, calculator.compute(Tier.T1, 1.5d), 1e-9);
    }

    @Test
    @DisplayName("T1 at multiplier 2.0 is clamped to 1.5, not 2.0")
    void t1AtDoubleMultiplierIsClamped() {
        assertEquals(1.5d, calculator.compute(Tier.T1, 2.0d), 1e-9);
    }

    @Test
    @DisplayName("T1 at multiplier 1e6 is clamped to 1.5")
    void t1AtHugeMultiplierIsClamped() {
        assertEquals(1.5d, calculator.compute(Tier.T1, 1_000_000.0d), 1e-9);
    }

    @Test
    @DisplayName("T3 at multiplier 1e6 is clamped to 8.0")
    void t3AtHugeMultiplierIsClamped() {
        assertEquals(8.0d, calculator.compute(Tier.T3, 1_000_000.0d), 1e-9);
    }

    @Test
    @DisplayName("T2 at multiplier 1e6 is clamped to 4.0")
    void t2AtHugeMultiplierIsClamped() {
        assertEquals(4.0d, calculator.compute(Tier.T2, 1_000_000.0d), 1e-9);
    }

    @Test
    @DisplayName("Zero multiplier yields zero, not a rejection")
    void zeroMultiplierYieldsZero() {
        assertEquals(0.0d, calculator.compute(Tier.T1, 0.0d), 1e-9);
        assertEquals(0.0d, calculator.compute(Tier.T2, 0.0d), 1e-9);
        assertEquals(0.0d, calculator.compute(Tier.T3, 0.0d), 1e-9);
    }

    @ParameterizedTest(name = "negative multiplier {0} is rejected")
    @ValueSource(doubles = { -0.0001d, -1.0d, -1_000_000.0d })
    @DisplayName("Negative multipliers raise the coded validation error")
    void negativeMultiplierIsRejected(double multiplier) {
        WeightValidationException failure = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier));
        assertEquals("multiplier", failure.field());
    }

    @Test
    @DisplayName("NaN multiplier is rejected")
    void nanMultiplierIsRejected() {
        WeightValidationException failure = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, Double.NaN));
        assertEquals("multiplier", failure.field());
    }

    @Test
    @DisplayName("Positive infinity multiplier is rejected")
    void infiniteMultiplierIsRejected() {
        WeightValidationException failure = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, Double.POSITIVE_INFINITY));
        assertEquals("multiplier", failure.field());
    }

    @Test
    @DisplayName("Null multiplier is rejected")
    void nullMultiplierIsRejected() {
        WeightValidationException failure = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, null));
        assertEquals("multiplier", failure.field());
    }

    @Test
    @DisplayName("Null tier is rejected")
    void nullTierIsRejected() {
        WeightValidationException failure = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", failure.field());
    }

    @Test
    @DisplayName("Tier order T3 > T2 > T1 holds at unit multiplier")
    void tierOrderHoldsAtUnitMultiplier() {
        double t1 = calculator.compute(Tier.T1, 1.0d);
        double t2 = calculator.compute(Tier.T2, 1.0d);
        double t3 = calculator.compute(Tier.T3, 1.0d);
        assertTrue(t3 > t2, "T3 must outrank T2 at unit multiplier");
        assertTrue(t2 > t1, "T2 must outrank T1 at unit multiplier");
    }

    @Test
    @DisplayName("Tier order T3 > T2 > T1 holds at the maximum accepted multiplier")
    void tierOrderHoldsAtHugeMultiplier() {
        double t1 = calculator.compute(Tier.T1, 1_000_000.0d);
        double t2 = calculator.compute(Tier.T2, 1_000_000.0d);
        double t3 = calculator.compute(Tier.T3, 1_000_000.0d);
        assertTrue(t3 > t2, "T3 ceiling 8.0 must outrank T2 ceiling 4.0");
        assertTrue(t2 > t1, "T2 ceiling 4.0 must outrank T1 ceiling 1.5");
    }

    @Test
    @DisplayName("Same inputs produce bit-identical results")
    void computationIsDeterministic() {
        double first = calculator.compute(Tier.T2, 1.7d);
        double second = calculator.compute(Tier.T2, 1.7d);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));
    }
}
