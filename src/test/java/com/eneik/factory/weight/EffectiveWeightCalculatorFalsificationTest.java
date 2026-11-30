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
 * <p>This suite does not try to confirm that the calculator works. It tries to
 * break it: it attacks the resolver with extreme and malformed multipliers and
 * asserts that the tier ceilings hold for every accepted input and that every
 * rejected input produces the coded validation error. A green run here is a
 * failed attempt at falsification, not a proof of correctness.
 *
 * <p>Matrix under test (from the acceptance criteria):
 * 0, 1, 1.5, 2, 10, 1e6, negative, NaN, null.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The accepted half of the matrix: finite, non-negative multipliers.
     * Each argument is (tier, multiplier, expectedEffectiveWeight).
     */
    static Stream<Arguments> acceptedMatrix() {
        return Stream.of(
                // T1: base 1.0, hard ceiling 1.5 -- the ceiling must win for every multiplier >= 1.5
                Arguments.of(Tier.T1, 0.0d, 0.0d),
                Arguments.of(Tier.T1, 1.0d, 1.0d),
                Arguments.of(Tier.T1, 1.5d, 1.5d),
                Arguments.of(Tier.T1, 2.0d, 1.5d),
                Arguments.of(Tier.T1, 10.0d, 1.5d),
                Arguments.of(Tier.T1, 1_000_000.0d, 1.5d),
                // T2: base 2.5, ceiling 4.0
                Arguments.of(Tier.T2, 0.0d, 0.0d),
                Arguments.of(Tier.T2, 1.0d, 2.5d),
                Arguments.of(Tier.T2, 1.5d, 3.75d),
                Arguments.of(Tier.T2, 2.0d, 4.0d),
                Arguments.of(Tier.T2, 10.0d, 4.0d),
                Arguments.of(Tier.T2, 1_000_000.0d, 4.0d),
                // T3: base 5.0, ceiling 8.0
                Arguments.of(Tier.T3, 0.0d, 0.0d),
                Arguments.of(Tier.T3, 1.0d, 5.0d),
                Arguments.of(Tier.T3, 1.5d, 7.5d),
                Arguments.of(Tier.T3, 2.0d, 8.0d),
                Arguments.of(Tier.T3, 10.0d, 8.0d),
                Arguments.of(Tier.T3, 1_000_000.0d, 8.0d));
    }

    @ParameterizedTest(name = "{0} x {1} -> {2}")
    @MethodSource("acceptedMatrix")
    @DisplayName("accepted multipliers resolve to the clamped effective weight")
    void acceptedMultipliersResolveToClampedWeight(Tier tier, double multiplier, double expected) {
        double actual = calculator.compute(tier, multiplier);
        assertEquals(expected, actual, 1e-12,
                () -> "effective weight for " + tier + " x " + multiplier);
        assertTrue(actual <= tier.ceiling(),
                () -> "result " + actual + " exceeded ceiling " + tier.ceiling() + " for " + tier);
    }

    @ParameterizedTest(name = "{0} never exceeds its ceiling")
    @ValueSource(strings = {"T1", "T2", "T3"})
    @DisplayName("no accepted multiplier can push a tier above its ceiling")
    void noAcceptedMultiplierExceedsCeiling(String tierName) {
        Tier tier = Tier.valueOf(tierName);
        double[] multipliers = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d, Double.MAX_VALUE};
        for (double multiplier : multipliers) {
            double actual = calculator.compute(tier, multiplier);
            assertTrue(actual <= tier.ceiling(),
                    () -> tier + " x " + multiplier + " produced " + actual
                            + " above ceiling " + tier.ceiling());
        }
    }

    @Test
    @DisplayName("T1 hard ceiling of 1.5 holds for the entire accepted matrix")
    void t1HardCeilingHolds() {
        double[] multipliers = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d, Double.MAX_VALUE};
        for (double multiplier : multipliers) {
            double actual = calculator.compute(Tier.T1, multiplier);
            assertTrue(actual <= 1.5d,
                    () -> "T1 x " + multiplier + " produced " + actual + " above the hard ceiling 1.5");
        }
    }

    @Test
    @DisplayName("tier order T3 > T2 > T1 is preserved at every accepted multiplier")
    void tierOrderIsPreserved() {
        double[] multipliers = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d};
        for (double multiplier : multipliers) {
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);
            assertTrue(t3 >= t2, () -> "T3 < T2 at multiplier " + multiplier);
            assertTrue(t2 >= t1, () -> "T2 < T1 at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("repeated resolution is bit-identical (deterministic)")
    void resolutionIsDeterministic() {
        double[] multipliers = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d};
        for (Tier tier : Tier.values()) {
            for (double multiplier : multipliers) {
                double first = calculator.compute(tier, multiplier);
                double second = calculator.compute(tier, multiplier);
                assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                        () -> "non-deterministic result for " + tier + " x " + multiplier);
            }
        }
    }

    @Test
    @DisplayName("negative multiplier is rejected with the coded validation error")
    void negativeMultiplierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, -1.0d));
        assertEquals("multiplier", error.field());
    }

    @Test
    @DisplayName("NaN multiplier is rejected with the coded validation error")
    void nanMultiplierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, Double.NaN));
        assertEquals("multiplier", error.field());
    }

    @Test
    @DisplayName("null multiplier is rejected with the coded validation error")
    void nullMultiplierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, null));
        assertEquals("multiplier", error.field());
    }

    @Test
    @DisplayName("infinite multiplier is rejected with the coded validation error")
    void infiniteMultiplierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, Double.POSITIVE_INFINITY));
        assertEquals("multiplier", error.field());
    }

    @Test
    @DisplayName("null tier is rejected with the coded validation error")
    void nullTierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", error.field());
    }

    @Test
    @DisplayName("rejected inputs never mutate the tier constants")
    void rejectedInputsDoNotMutateTierConstants() {
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, -1.0d));
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, Double.NaN));
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, null));
        assertEquals(1.0d, Tier.T1.baseWeight(), 0.0d);
        assertEquals(1.5d, Tier.T1.ceiling(), 0.0d);
        assertEquals(2.5d, Tier.T2.baseWeight(), 0.0d);
        assertEquals(4.0d, Tier.T2.ceiling(), 0.0d);
        assertEquals(5.0d, Tier.T3.baseWeight(), 0.0d);
        assertEquals(8.0d, Tier.T3.ceiling(), 0.0d);
    }
}
