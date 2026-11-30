package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Falsification suite for {@link EffectiveWeightCalculator}.
 *
 * <p>Popper (D008): a green run is only meaningful if the suite actively tries
 * to break the ceiling. This suite attacks the calculator with extreme and
 * malformed multipliers and asserts that no accepted result ever exceeds the
 * tier ceiling, and that every rejected value raises the coded validation
 * error instead of being silently clamped.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /** The full multiplier matrix from the acceptance criteria. */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d);
    }

    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0d, -0.0001d, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY);
    }

    @ParameterizedTest(name = "T1 multiplier={0} stays at or below 1.5")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 hard ceiling 1.5 is never exceeded for any accepted multiplier")
    void t1NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);
        assertTrue(result <= 1.5d, "T1 result " + result + " exceeded hard ceiling 1.5 for multiplier " + multiplier);
        assertTrue(result >= 0.0d, "T1 result " + result + " was negative for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T2 multiplier={0} stays at or below 4.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 ceiling 4.0 is never exceeded for any accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);
        assertTrue(result <= 4.0d, "T2 result " + result + " exceeded ceiling 4.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 multiplier={0} stays at or below 8.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 ceiling 8.0 is never exceeded for any accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);
        assertTrue(result <= 8.0d, "T3 result " + result + " exceeded ceiling 8.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "rejected multiplier={0} raises coded validation error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("Negative, NaN and infinite multipliers raise WeightValidationException on the multiplier field")
    void rejectedMultipliersRaiseCodedError(double multiplier) {
        for (Tier tier : Tier.values()) {
            WeightValidationException error = assertThrows(
                    WeightValidationException.class,
                    () -> calculator.compute(tier, multiplier),
                    "tier " + tier + " accepted invalid multiplier " + multiplier);
            assertEquals("multiplier", error.field(), "coded error field must identify the multiplier");
        }
    }

    @Test
    @DisplayName("Null multiplier raises coded validation error")
    void nullMultiplierRaisesCodedError() {
        WeightValidationException error = assertThrows(
                WeightValidationException.class, () -> calculator.compute(Tier.T1, null));
        assertEquals("multiplier", error.field());
    }

    @Test
    @DisplayName("Null tier raises coded validation error")
    void nullTierRaisesCodedError() {
        WeightValidationException error = assertThrows(
                WeightValidationException.class, () -> calculator.compute(null, 1.0d));
        assertEquals("tier", error.field());
    }

    @Test
    @DisplayName("Tier order T3 > T2 > T1 holds at multiplier 1.0")
    void tierOrderHoldsAtBaseMultiplier() {
        double t1 = calculator.compute(Tier.T1, 1.0d);
        double t2 = calculator.compute(Tier.T2, 1.0d);
        double t3 = calculator.compute(Tier.T3, 1.0d);
        assertTrue(t3 > t2, "T3 (" + t3 + ") must outrank T2 (" + t2 + ")");
        assertTrue(t2 > t1, "T2 (" + t2 + ") must outrank T1 (" + t1 + ")");
    }

    @Test
    @DisplayName("Tier order T3 > T2 > T1 survives the largest accepted multiplier")
    void tierOrderHoldsAtExtremeMultiplier() {
        double t1 = calculator.compute(Tier.T1, 1_000_000.0d);
        double t2 = calculator.compute(Tier.T2, 1_000_000.0d);
        double t3 = calculator.compute(Tier.T3, 1_000_000.0d);
        assertEquals(1.5d, t1, 0.0d);
        assertEquals(4.0d, t2, 0.0d);
        assertEquals(8.0d, t3, 0.0d);
        assertTrue(t3 > t2 && t2 > t1, "clamped ceilings must preserve tier order");
    }

    @Test
    @DisplayName("Same inputs produce bit-identical results")
    void computationIsDeterministic() {
        double first = calculator.compute(Tier.T2, 1.7d);
        double second = calculator.compute(Tier.T2, 1.7d);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));
    }

    @Test
    @DisplayName("Tested matrix size is reported and non-trivial")
    void matrixSizeIsReported() {
        List<Double> accepted = acceptedMultipliers().toList();
        List<Double> rejected = rejectedMultipliers().toList();
        int tiers = Tier.values().length;
        int cases = (accepted.size() + rejected.size()) * tiers;
        assertTrue(cases >= 30, "falsification matrix must exercise at least 30 tier/multiplier cases, was " + cases);
    }
}
