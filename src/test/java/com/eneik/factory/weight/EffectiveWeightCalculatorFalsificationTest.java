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
 * <p>Popper D008: a green run is only meaningful if the suite actively tries to
 * break the ceiling. The matrix below deliberately includes values the brief
 * never enumerated (0, 1e6, negative, NaN, null) so that the T1 hard ceiling of
 * 1.5 and the T3 &gt;&gt; T2 &gt;&gt; T1 ordering are proven, not assumed.</p>
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The falsification matrix. Each entry is a multiplier that either must be
     * accepted (and clamped) or must be rejected with a coded validation error.
     */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d);
    }

    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0d, -0.0001d, -1_000_000.0d, Double.NaN,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY);
    }

    @ParameterizedTest(name = "T1 with multiplier {0} never exceeds 1.5")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 hard ceiling holds for every accepted multiplier")
    void t1NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);
        assertTrue(result <= 1.5d,
                "T1 effective weight must never exceed 1.5 but was " + result
                        + " for multiplier " + multiplier);
        assertTrue(result >= 0.0d,
                "T1 effective weight must never be negative but was " + result);
    }

    @ParameterizedTest(name = "T2 with multiplier {0} never exceeds 4.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 ceiling holds for every accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);
        assertTrue(result <= 4.0d,
                "T2 effective weight must never exceed 4.0 but was " + result
                        + " for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 with multiplier {0} never exceeds 8.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 ceiling holds for every accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);
        assertTrue(result <= 8.0d,
                "T3 effective weight must never exceed 8.0 but was " + result
                        + " for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "rejected multiplier {0} raises a coded validation error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("Malformed multipliers are rejected, never silently clamped")
    void malformedMultipliersAreRejected(double multiplier) {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier),
                "multiplier " + multiplier + " must be rejected");
        assertEquals("multiplier", error.field(),
                "the coded validation error must name the offending field");
    }

    @Test
    @DisplayName("A null multiplier is rejected with a coded validation error")
    void nullMultiplierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, null));
        assertEquals("multiplier", error.field());
    }

    @Test
    @DisplayName("A null tier is rejected with a coded validation error")
    void nullTierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", error.field());
    }

    @ParameterizedTest(name = "multiplier {0} is deterministic across repeated calls")
    @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
    @DisplayName("The same inputs always produce a bit-identical result")
    void computationIsDeterministic(double multiplier) {
        for (Tier tier : Tier.values()) {
            double first = calculator.compute(tier, multiplier);
            double second = calculator.compute(tier, multiplier);
            assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                    "non-deterministic result for " + tier + " at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("Tier order T3 >> T2 >> T1 holds at the ceiling for extreme multipliers")
    void tierOrderHoldsAtCeiling() {
        double t1 = calculator.compute(Tier.T1, 1_000_000.0d);
        double t2 = calculator.compute(Tier.T2, 1_000_000.0d);
        double t3 = calculator.compute(Tier.T3, 1_000_000.0d);
        assertTrue(t3 > t2, "T3 ceiling must strictly outrank T2 ceiling: " + t3 + " vs " + t2);
        assertTrue(t2 > t1, "T2 ceiling must strictly outrank T1 ceiling: " + t2 + " vs " + t1);
        assertEquals(8.0d, t3, 1e-9d);
        assertEquals(4.0d, t2, 1e-9d);
        assertEquals(1.5d, t1, 1e-9d);
    }

    @Test
    @DisplayName("Tier order holds at the base for multiplier 1.0")
    void tierOrderHoldsAtBase() {
        double t1 = calculator.compute(Tier.T1, 1.0d);
        double t2 = calculator.compute(Tier.T2, 1.0d);
        double t3 = calculator.compute(Tier.T3, 1.0d);
        assertTrue(t3 > t2 && t2 > t1,
                "base ordering must be T3 > T2 > T1 but was " + t3 + " / " + t2 + " / " + t1);
    }
}
