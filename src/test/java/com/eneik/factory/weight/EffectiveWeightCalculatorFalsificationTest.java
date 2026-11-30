package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Falsification suite for {@link EffectiveWeightCalculator}.
 *
 * <p>Purpose: actively attack the resolver with extreme and malformed
 * multipliers so that the tier ceilings are proven for inputs the brief never
 * enumerated. A green run here is a failed attempt at falsification, not a
 * proof of correctness.
 *
 * <p>Invariants under attack:
 * <ul>
 *   <li>T1 never exceeds 1.5 under any accepted multiplier</li>
 *   <li>T2 never exceeds 4.0 under any accepted multiplier</li>
 *   <li>T3 never exceeds 8.0 under any accepted multiplier</li>
 *   <li>every rejected multiplier raises {@link WeightValidationException}</li>
 * </ul>
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The full falsification matrix: zero, identity, boundary, above-ceiling,
     * extreme, and the malformed values that must be rejected.
     */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(
                0.0d,
                1.0d,
                1.5d,
                2.0d,
                10.0d,
                1_000_000.0d,
                Double.MAX_VALUE);
    }

    static Stream<Double> rejectedMultipliers() {
        return Stream.of(
                -1.0d,
                -0.0001d,
                Double.NEGATIVE_INFINITY,
                Double.POSITIVE_INFINITY,
                Double.NaN);
    }

    static Stream<Arguments> acceptedMatrix() {
        return acceptedMultipliers().flatMap(multiplier -> Stream.of(
                Arguments.of(Tier.T1, multiplier),
                Arguments.of(Tier.T2, multiplier),
                Arguments.of(Tier.T3, multiplier)));
    }

    static Stream<Arguments> rejectedMatrix() {
        return rejectedMultipliers().flatMap(multiplier -> Stream.of(
                Arguments.of(Tier.T1, multiplier),
                Arguments.of(Tier.T2, multiplier),
                Arguments.of(Tier.T3, multiplier)));
    }

    @ParameterizedTest(name = "{0} x {1} is clamped to min(base*multiplier, ceiling)")
    @MethodSource("acceptedMatrix")
    @DisplayName("accepted multipliers produce the exact clamped effective weight")
    void acceptedMultipliersProduceClampedWeight(Tier tier, double multiplier) {
        double expected = Math.min(tier.baseWeight() * multiplier, tier.ceiling());

        double actual = calculator.compute(tier, multiplier);

        assertEquals(expected, actual, 0.0d,
                "effective weight must equal min(base*multiplier, ceiling)");
        assertTrue(actual <= tier.ceiling(),
                "effective weight must never exceed the tier ceiling");
    }

    @ParameterizedTest(name = "T1 x {0} never exceeds 1.5")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 hard ceiling of 1.5 holds for every accepted multiplier")
    void t1NeverExceedsHardCeiling(double multiplier) {
        double actual = calculator.compute(Tier.T1, multiplier);

        assertTrue(actual <= 1.5d,
                "T1 effective weight " + actual + " exceeded hard ceiling 1.5 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T2 x {0} never exceeds 4.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 ceiling of 4.0 holds for every accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double actual = calculator.compute(Tier.T2, multiplier);

        assertTrue(actual <= 4.0d,
                "T2 effective weight " + actual + " exceeded ceiling 4.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 x {0} never exceeds 8.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 ceiling of 8.0 holds for every accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double actual = calculator.compute(Tier.T3, multiplier);

        assertTrue(actual <= 8.0d,
                "T3 effective weight " + actual + " exceeded ceiling 8.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "{0} x {1} is rejected with a coded validation error")
    @MethodSource("rejectedMatrix")
    @DisplayName("malformed multipliers raise WeightValidationException on the multiplier field")
    void rejectedMultipliersRaiseCodedValidationError(Tier tier, double multiplier) {
        WeightValidationException error = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(tier, multiplier),
                "multiplier " + multiplier + " must be rejected, not silently clamped");

        assertEquals("multiplier", error.field(),
                "the coded validation error must identify the multiplier field");
    }

    @Test
    @DisplayName("null multiplier is rejected with a coded validation error")
    void nullMultiplierIsRejected() {
        WeightValidationException error = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(Tier.T1, null));

        assertEquals("multiplier", error.field());
    }

    @Test
    @DisplayName("null tier is rejected with a coded validation error")
    void nullTierIsRejected() {
        WeightValidationException error = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));

        assertEquals("tier", error.field());
    }

    @ParameterizedTest(name = "{0} is deterministic across repeated calls")
    @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
    @DisplayName("the same inputs always produce a bit-identical result")
    void computationIsDeterministic(double multiplier) {
        for (Tier tier : Tier.values()) {
            double first = calculator.compute(tier, multiplier);
            double second = calculator.compute(tier, multiplier);

            assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                    "repeated computation for " + tier + " x " + multiplier + " must be bit-identical");
        }
    }

    @Test
    @DisplayName("tier order T3 > T2 > T1 holds at the identity multiplier")
    void tierOrderHoldsAtIdentity() {
        double t1 = calculator.compute(Tier.T1, 1.0d);
        double t2 = calculator.compute(Tier.T2, 1.0d);
        double t3 = calculator.compute(Tier.T3, 1.0d);

        assertTrue(t3 > t2, "T3 base weight must exceed T2 base weight");
        assertTrue(t2 > t1, "T2 base weight must exceed T1 base weight");
    }
}
