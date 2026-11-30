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
 * <p>Popper (BARCAN-TAG-06): a green run is only a failed attempt at
 * falsification. These tests actively attack the calculator with extreme and
 * malformed multipliers to prove the T1 hard ceiling (1.5) and the tier order
 * T3 &gt; T2 &gt; T1 hold for inputs the brief never enumerated.
 *
 * <p>Matrix under test: 0, 1, 1.5, 2, 10, 1e6, negative, NaN, null.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /** Accepted (finite, non-negative) multipliers from the acceptance matrix. */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d);
    }

    /** Rejected multipliers from the acceptance matrix. */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0d, -0.0001d, -1_000_000.0d, Double.NaN,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY);
    }

    @ParameterizedTest(name = "T1 ceiling holds for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 never exceeds its hard ceiling of 1.5 under any accepted multiplier")
    void t1NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);
        assertTrue(result <= Tier.T1.ceiling(),
                "T1 effective weight " + result + " exceeded ceiling 1.5 for multiplier " + multiplier);
        assertTrue(result >= 0.0d, "T1 effective weight must never be negative");
    }

    @ParameterizedTest(name = "T2 ceiling holds for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 never exceeds its ceiling of 4.0 under any accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);
        assertTrue(result <= Tier.T2.ceiling(),
                "T2 effective weight " + result + " exceeded ceiling 4.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 ceiling holds for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 never exceeds its ceiling of 8.0 under any accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);
        assertTrue(result <= Tier.T3.ceiling(),
                "T3 effective weight " + result + " exceeded ceiling 8.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "rejected multiplier={0} raises coded error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("Negative, NaN and infinite multipliers raise the coded validation error")
    void rejectedMultipliersRaiseCodedError(double multiplier) {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier));
        assertEquals("multiplier", ex.field(), "validation error must be coded on the multiplier field");
    }

    @Test
    @DisplayName("Null multiplier raises the coded validation error")
    void nullMultiplierRaisesCodedError() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, null));
        assertEquals("multiplier", ex.field());
    }

    @Test
    @DisplayName("Null tier raises the coded validation error")
    void nullTierRaisesCodedError() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", ex.field());
    }

    @ParameterizedTest(name = "tier order holds for multiplier={0}")
    @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
    @DisplayName("T3 >= T2 >= T1 for every accepted multiplier")
    void tierOrderHolds(double multiplier) {
        double t1 = calculator.compute(Tier.T1, multiplier);
        double t2 = calculator.compute(Tier.T2, multiplier);
        double t3 = calculator.compute(Tier.T3, multiplier);
        assertTrue(t3 >= t2, "T3 (" + t3 + ") must not rank below T2 (" + t2 + ")");
        assertTrue(t2 >= t1, "T2 (" + t2 + ") must not rank below T1 (" + t1 + ")");
    }

    @Test
    @DisplayName("Extreme multiplier saturates exactly at the ceiling, never above")
    void extremeMultiplierSaturatesAtCeiling() {
        assertEquals(Tier.T1.ceiling(), calculator.compute(Tier.T1, 1_000_000.0d), 0.0d);
        assertEquals(Tier.T2.ceiling(), calculator.compute(Tier.T2, 1_000_000.0d), 0.0d);
        assertEquals(Tier.T3.ceiling(), calculator.compute(Tier.T3, 1_000_000.0d), 0.0d);
    }

    @Test
    @DisplayName("Zero multiplier yields zero, not the base weight")
    void zeroMultiplierYieldsZero() {
        assertEquals(0.0d, calculator.compute(Tier.T1, 0.0d), 0.0d);
        assertEquals(0.0d, calculator.compute(Tier.T2, 0.0d), 0.0d);
        assertEquals(0.0d, calculator.compute(Tier.T3, 0.0d), 0.0d);
    }

    @Test
    @DisplayName("Same inputs produce bit-identical results (determinism)")
    void computationIsDeterministic() {
        double first = calculator.compute(Tier.T2, 1.5d);
        double second = calculator.compute(Tier.T2, 1.5d);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));
    }
}
