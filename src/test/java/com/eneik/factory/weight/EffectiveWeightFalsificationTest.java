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
 * <p>The matrix deliberately contains values the brief never enumerated
 * (1e6, NaN, null, negative) so that the ceiling clamp and the typed
 * validation error are both attacked rather than merely observed.</p>
 */
class EffectiveWeightFalsificationTest {

    private static final double EPSILON = 1e-9d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /** Accepted multipliers: every one of these must resolve to a clamped value. */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d);
    }

    /** Rejected multipliers: every one of these must raise the coded validation error. */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0d, -0.0001d, Double.NaN,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY);
    }

    @ParameterizedTest(name = "T1 multiplier {0} never exceeds the 1.5 hard ceiling")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 hard ceiling holds for every accepted multiplier")
    void t1NeverExceedsHardCeiling(double multiplier) {
        double resolved = calculator.compute(Tier.T1, multiplier);

        assertTrue(resolved <= Tier.T1.ceiling() + EPSILON,
                "T1 resolved to " + resolved + " for multiplier " + multiplier
                        + ", above the hard ceiling " + Tier.T1.ceiling());
        assertTrue(resolved >= 0.0d,
                "T1 resolved to a negative weight " + resolved);
    }

    @ParameterizedTest(name = "T2 multiplier {0} never exceeds the 4.0 ceiling")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 ceiling holds for every accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double resolved = calculator.compute(Tier.T2, multiplier);

        assertTrue(resolved <= Tier.T2.ceiling() + EPSILON,
                "T2 resolved to " + resolved + " for multiplier " + multiplier
                        + ", above the ceiling " + Tier.T2.ceiling());
    }

    @ParameterizedTest(name = "T3 multiplier {0} never exceeds the 8.0 ceiling")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 ceiling holds for every accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double resolved = calculator.compute(Tier.T3, multiplier);

        assertTrue(resolved <= Tier.T3.ceiling() + EPSILON,
                "T3 resolved to " + resolved + " for multiplier " + multiplier
                        + ", above the ceiling " + Tier.T3.ceiling());
    }

    @ParameterizedTest(name = "multiplier {0} is rejected with a coded validation error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("Non-finite and negative multipliers raise WeightValidationException")
    void rejectedMultipliersRaiseCodedValidationError(double multiplier) {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier));

        assertEquals("multiplier", error.field(),
                "validation error must name the offending field");
    }

    @Test
    @DisplayName("A null multiplier raises a coded validation error, not a NullPointerException")
    void nullMultiplierRaisesCodedValidationError() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, null));

        assertEquals("multiplier", error.field());
    }

    @Test
    @DisplayName("A null tier raises a coded validation error")
    void nullTierRaisesCodedValidationError() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));

        assertEquals("tier", error.field());
    }

    @ParameterizedTest(name = "tier {0} clamps at its own ceiling for multiplier 1e6")
    @ValueSource(strings = {"T1", "T2", "T3"})
    @DisplayName("An extreme multiplier clamps exactly at the tier ceiling")
    void extremeMultiplierClampsExactlyAtCeiling(String tierName) {
        Tier tier = Tier.valueOf(tierName);

        double resolved = calculator.compute(tier, 1_000_000.0d);

        assertEquals(tier.ceiling(), resolved, EPSILON,
                tierName + " must clamp exactly at its ceiling under an extreme multiplier");
    }

    @Test
    @DisplayName("Tier order is strict: T3 ceiling > T2 ceiling > T1 ceiling")
    void tierOrderIsStrict() {
        assertTrue(Tier.T3.ceiling() > Tier.T2.ceiling(),
                "T3 ceiling must exceed T2 ceiling");
        assertTrue(Tier.T2.ceiling() > Tier.T1.ceiling(),
                "T2 ceiling must exceed T1 ceiling");
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight(),
                "T3 base weight must exceed T2 base weight");
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight(),
                "T2 base weight must exceed T1 base weight");
    }

    @Test
    @DisplayName("The same inputs produce a bit-identical result")
    void resolutionIsDeterministic() {
        double first = calculator.compute(Tier.T2, 1.5d);
        double second = calculator.compute(Tier.T2, 1.5d);

        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                "repeated resolution of identical inputs must be bit-identical");
    }
}
