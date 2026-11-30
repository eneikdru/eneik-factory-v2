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
 * <p>Attempts to break the tier ceilings with extreme and malformed multipliers.
 * A green run here is a failed falsification attempt, not a proof of correctness:
 * every accepted value is asserted to be at or below the tier ceiling, and every
 * rejected value is asserted to raise the coded {@link WeightValidationException}
 * with the expected field, so a silent clamp cannot pass unnoticed.
 */
class EffectiveWeightFalsificationTest {

    private static final double EPSILON = 1e-9d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /** The multiplier matrix from the acceptance criteria, plus boundary probes. */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d, Double.MAX_VALUE);
    }

    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-0.0001d, -1.0d, -1_000_000.0d, Double.NaN,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY);
    }

    @ParameterizedTest(name = "T1 with multiplier {0} never exceeds 1.5")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 hard ceiling holds for every accepted multiplier")
    void t1NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);
        assertTrue(result <= Tier.T1.ceiling() + EPSILON,
                "T1 result " + result + " exceeded ceiling 1.5 for multiplier " + multiplier);
        assertTrue(result >= 0.0d, "T1 result must never be negative");
    }

    @ParameterizedTest(name = "T2 with multiplier {0} never exceeds 4.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 ceiling holds for every accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);
        assertTrue(result <= Tier.T2.ceiling() + EPSILON,
                "T2 result " + result + " exceeded ceiling 4.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 with multiplier {0} never exceeds 8.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 ceiling holds for every accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);
        assertTrue(result <= Tier.T3.ceiling() + EPSILON,
                "T3 result " + result + " exceeded ceiling 8.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T1 rejects multiplier {0} with a coded error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("T1 rejects malformed multipliers with WeightValidationException")
    void t1RejectsMalformedMultiplier(double multiplier) {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier));
        assertEquals("multiplier", error.field());
    }

    @ParameterizedTest(name = "T2 rejects multiplier {0} with a coded error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("T2 rejects malformed multipliers with WeightValidationException")
    void t2RejectsMalformedMultiplier(double multiplier) {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T2, multiplier));
        assertEquals("multiplier", error.field());
    }

    @ParameterizedTest(name = "T3 rejects multiplier {0} with a coded error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("T3 rejects malformed multipliers with WeightValidationException")
    void t3RejectsMalformedMultiplier(double multiplier) {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T3, multiplier));
        assertEquals("multiplier", error.field());
    }

    @Test
    @DisplayName("null multiplier is rejected with a coded error, never silently clamped")
    void nullMultiplierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, null));
        assertEquals("multiplier", error.field());
    }

    @Test
    @DisplayName("null tier is rejected with a coded error")
    void nullTierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", error.field());
    }

    @ParameterizedTest(name = "tier order T3 > T2 > T1 at multiplier {0}")
    @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
    @DisplayName("Tier order is preserved for every accepted multiplier")
    void tierOrderIsPreserved(double multiplier) {
        double t1 = calculator.compute(Tier.T1, multiplier);
        double t2 = calculator.compute(Tier.T2, multiplier);
        double t3 = calculator.compute(Tier.T3, multiplier);
        assertTrue(t3 >= t2, "T3 (" + t3 + ") must be >= T2 (" + t2 + ")");
        assertTrue(t2 >= t1, "T2 (" + t2 + ") must be >= T1 (" + t1 + ")");
    }

    @Test
    @DisplayName("The same inputs always produce a bit-identical result")
    void computationIsDeterministic() {
        double first = calculator.compute(Tier.T3, 1.7d);
        double second = calculator.compute(Tier.T3, 1.7d);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));
    }

    @Test
    @DisplayName("The matrix size is reported so the falsification report is auditable")
    void matrixSizeIsReported() {
        long accepted = acceptedMultipliers().count();
        long rejected = rejectedMultipliers().count();
        long tiers = Tier.values().length;
        long total = (accepted + rejected) * tiers + 3;
        assertTrue(total >= 30,
                "Falsification matrix must cover at least 30 tier/multiplier combinations, was " + total);
    }
}
