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
 * <p>Popper D008: the goal is not to confirm that the calculator works, but to
 * attack it with multipliers the original brief never enumerated and to show
 * that no accepted input can push a tier above its hard ceiling, while every
 * malformed input is rejected with the typed validation error instead of being
 * silently clamped.
 *
 * <p>Tarski T-schema: a PASS here means the ceiling condition really held in
 * this run for the enumerated matrix, not that a report claims it did.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The falsification matrix: zero, identity, fractional, above-ceiling,
     * extreme, and the largest finite double. Malformed values (negative, NaN,
     * null, infinities) are covered by the rejection tests below.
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

    @ParameterizedTest(name = "T1 with multiplier {0} never exceeds 1.5")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 hard ceiling holds for every accepted multiplier")
    void t1NeverExceedsHardCeiling(double multiplier) {
        double effective = calculator.compute(Tier.T1, multiplier);

        assertTrue(effective <= 1.5d,
                "T1 effective weight must never exceed 1.5 but was " + effective
                        + " for multiplier " + multiplier);
        assertTrue(effective >= 0.0d,
                "T1 effective weight must never be negative but was " + effective);
    }

    @ParameterizedTest(name = "T2 with multiplier {0} never exceeds 4.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 ceiling holds for every accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double effective = calculator.compute(Tier.T2, multiplier);

        assertTrue(effective <= 4.0d,
                "T2 effective weight must never exceed 4.0 but was " + effective
                        + " for multiplier " + multiplier);
        assertTrue(effective >= 0.0d,
                "T2 effective weight must never be negative but was " + effective);
    }

    @ParameterizedTest(name = "T3 with multiplier {0} never exceeds 8.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 ceiling holds for every accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double effective = calculator.compute(Tier.T3, multiplier);

        assertTrue(effective <= 8.0d,
                "T3 effective weight must never exceed 8.0 but was " + effective
                        + " for multiplier " + multiplier);
        assertTrue(effective >= 0.0d,
                "T3 effective weight must never be negative but was " + effective);
    }

    @Test
    @DisplayName("Extreme multiplier saturates exactly at the ceiling, not above it")
    void extremeMultiplierSaturatesAtCeiling() {
        assertEquals(1.5d, calculator.compute(Tier.T1, 1_000_000.0d), 0.0d);
        assertEquals(4.0d, calculator.compute(Tier.T2, 1_000_000.0d), 0.0d);
        assertEquals(8.0d, calculator.compute(Tier.T3, 1_000_000.0d), 0.0d);
    }

    @Test
    @DisplayName("Zero multiplier yields zero for every tier")
    void zeroMultiplierYieldsZero() {
        assertEquals(0.0d, calculator.compute(Tier.T1, 0.0d), 0.0d);
        assertEquals(0.0d, calculator.compute(Tier.T2, 0.0d), 0.0d);
        assertEquals(0.0d, calculator.compute(Tier.T3, 0.0d), 0.0d);
    }

    @Test
    @DisplayName("Identity multiplier yields the tier base weight")
    void identityMultiplierYieldsBaseWeight() {
        assertEquals(Tier.T1.baseWeight(), calculator.compute(Tier.T1, 1.0d), 0.0d);
        assertEquals(Tier.T2.baseWeight(), calculator.compute(Tier.T2, 1.0d), 0.0d);
        assertEquals(Tier.T3.baseWeight(), calculator.compute(Tier.T3, 1.0d), 0.0d);
    }

    @Test
    @DisplayName("Tier order T3 >> T2 >> T1 holds under the same multiplier")
    void tierOrderHoldsUnderSameMultiplier() {
        for (double multiplier : new double[] {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d}) {
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);

            assertTrue(t3 >= t2,
                    "T3 must be at least T2 for multiplier " + multiplier
                            + " but T3=" + t3 + " and T2=" + t2);
            assertTrue(t2 >= t1,
                    "T2 must be at least T1 for multiplier " + multiplier
                            + " but T2=" + t2 + " and T1=" + t1);
        }
    }

    @Test
    @DisplayName("Declared ceilings are the authoritative 1.5 / 4.0 / 8.0")
    void declaredCeilingsAreAuthoritative() {
        assertEquals(1.5d, Tier.T1.ceiling(), 0.0d);
        assertEquals(4.0d, Tier.T2.ceiling(), 0.0d);
        assertEquals(8.0d, Tier.T3.ceiling(), 0.0d);
        assertEquals(1.0d, Tier.T1.baseWeight(), 0.0d);
        assertEquals(2.5d, Tier.T2.baseWeight(), 0.0d);
        assertEquals(5.0d, Tier.T3.baseWeight(), 0.0d);
    }

    @ParameterizedTest(name = "negative multiplier {0} is rejected")
    @ValueSource(doubles = {-0.0001d, -1.0d, -1_000_000.0d, -Double.MAX_VALUE})
    @DisplayName("Negative multipliers raise the coded validation error")
    void negativeMultiplierIsRejected(double multiplier) {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier));
        assertEquals("multiplier", error.field());
    }

    @Test
    @DisplayName("NaN multiplier raises the coded validation error")
    void nanMultiplierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, Double.NaN));
        assertEquals("multiplier", error.field());
    }

    @Test
    @DisplayName("Infinite multipliers raise the coded validation error")
    void infiniteMultiplierIsRejected() {
        WeightValidationException positive = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, Double.POSITIVE_INFINITY));
        assertEquals("multiplier", positive.field());

        WeightValidationException negative = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, Double.NEGATIVE_INFINITY));
        assertEquals("multiplier", negative.field());
    }

    @Test
    @DisplayName("Null multiplier raises the coded validation error")
    void nullMultiplierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, null));
        assertEquals("multiplier", error.field());
    }

    @Test
    @DisplayName("Null tier raises the coded validation error")
    void nullTierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", error.field());
    }

    @Test
    @DisplayName("Same inputs always produce a bit-identical result")
    void computationIsDeterministic() {
        for (double multiplier : new double[] {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d}) {
            for (Tier tier : Tier.values()) {
                double first = calculator.compute(tier, multiplier);
                double second = calculator.compute(tier, multiplier);
                assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                        "Non-deterministic result for " + tier + " with multiplier " + multiplier);
            }
        }
    }
}
