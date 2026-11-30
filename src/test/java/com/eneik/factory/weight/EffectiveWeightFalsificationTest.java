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
 * Falsification suite for the effective-weight resolver.
 *
 * <p>This suite does not try to confirm that the calculator works. It tries to
 * break it: every tier is attacked with multipliers the original brief never
 * enumerated (zero, fractional, huge, negative, NaN, null) and the assertions
 * are the ceilings themselves, not a re-derivation of the formula.</p>
 *
 * <p>Determinism: the matrix is a fixed literal, there is no randomness and no
 * clock input, so a PASS here is reproducible on any machine.</p>
 */
class EffectiveWeightFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /** The falsification matrix: accepted multipliers. */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d);
    }

    @ParameterizedTest(name = "T1 ceiling holds for multiplier {0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 never exceeds its hard ceiling of 1.5 under any accepted multiplier")
    void t1NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);
        assertTrue(result <= 1.5d, "T1 result " + result + " exceeded hard ceiling 1.5 for multiplier " + multiplier);
        assertTrue(result >= 0.0d, "T1 result must never be negative, got " + result);
    }

    @ParameterizedTest(name = "T2 ceiling holds for multiplier {0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 never exceeds its ceiling of 4.0 under any accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);
        assertTrue(result <= 4.0d, "T2 result " + result + " exceeded ceiling 4.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 ceiling holds for multiplier {0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 never exceeds its ceiling of 8.0 under any accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);
        assertTrue(result <= 8.0d, "T3 result " + result + " exceeded ceiling 8.0 for multiplier " + multiplier);
    }

    @Test
    @DisplayName("T1 is clamped exactly at 1.5 for a multiplier that would overshoot")
    void t1ClampsExactlyAtCeiling() {
        // 1.0 * 2.0 = 2.0 raw, must clamp to exactly 1.5.
        assertEquals(1.5d, calculator.compute(Tier.T1, 2.0d), 0.0d);
        // 1.0 * 1e6 raw is astronomically above the ceiling.
        assertEquals(1.5d, calculator.compute(Tier.T1, 1_000_000.0d), 0.0d);
    }

    @Test
    @DisplayName("T2 and T3 clamp exactly at their ceilings for an overshooting multiplier")
    void t2AndT3ClampExactlyAtCeiling() {
        assertEquals(4.0d, calculator.compute(Tier.T2, 10.0d), 0.0d);
        assertEquals(8.0d, calculator.compute(Tier.T3, 10.0d), 0.0d);
    }

    @Test
    @DisplayName("A zero multiplier yields zero, not the base weight")
    void zeroMultiplierYieldsZero() {
        assertEquals(0.0d, calculator.compute(Tier.T1, 0.0d), 0.0d);
        assertEquals(0.0d, calculator.compute(Tier.T2, 0.0d), 0.0d);
        assertEquals(0.0d, calculator.compute(Tier.T3, 0.0d), 0.0d);
    }

    @Test
    @DisplayName("A unit multiplier yields exactly the tier base weight")
    void unitMultiplierYieldsBaseWeight() {
        assertEquals(Tier.T1.baseWeight(), calculator.compute(Tier.T1, 1.0d), 0.0d);
        assertEquals(Tier.T2.baseWeight(), calculator.compute(Tier.T2, 1.0d), 0.0d);
        assertEquals(Tier.T3.baseWeight(), calculator.compute(Tier.T3, 1.0d), 0.0d);
    }

    @Test
    @DisplayName("A negative multiplier is rejected with a coded validation error on the multiplier field")
    void negativeMultiplierIsRejected() {
        WeightValidationException error = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(Tier.T1, -1.0d));
        assertEquals("multiplier", error.field());
    }

    @Test
    @DisplayName("A NaN multiplier is rejected with a coded validation error on the multiplier field")
    void nanMultiplierIsRejected() {
        WeightValidationException error = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(Tier.T1, Double.NaN));
        assertEquals("multiplier", error.field());
    }

    @Test
    @DisplayName("An infinite multiplier is rejected rather than silently clamped")
    void infiniteMultiplierIsRejected() {
        WeightValidationException error = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(Tier.T1, Double.POSITIVE_INFINITY));
        assertEquals("multiplier", error.field());
    }

    @Test
    @DisplayName("A null multiplier is rejected with a coded validation error on the multiplier field")
    void nullMultiplierIsRejected() {
        WeightValidationException error = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(Tier.T1, null));
        assertEquals("multiplier", error.field());
    }

    @Test
    @DisplayName("A null tier is rejected with a coded validation error on the tier field")
    void nullTierIsRejected() {
        WeightValidationException error = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", error.field());
    }

    @ParameterizedTest(name = "tier order holds for multiplier {0}")
    @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
    @DisplayName("T3 outranks T2 outranks T1 for every accepted multiplier")
    void tierOrderIsPreserved(double multiplier) {
        double t1 = calculator.compute(Tier.T1, multiplier);
        double t2 = calculator.compute(Tier.T2, multiplier);
        double t3 = calculator.compute(Tier.T3, multiplier);
        assertTrue(t3 >= t2, "T3 (" + t3 + ") must not rank below T2 (" + t2 + ")");
        assertTrue(t2 >= t1, "T2 (" + t2 + ") must not rank below T1 (" + t1 + ")");
    }

    @Test
    @DisplayName("The same inputs always produce a bit-identical result")
    void computationIsDeterministic() {
        double first = calculator.compute(Tier.T2, 1.5d);
        double second = calculator.compute(Tier.T2, 1.5d);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));
    }
}
