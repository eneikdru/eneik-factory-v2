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
 * break it: it feeds the resolver a matrix of extreme and malformed multipliers
 * and asserts that the tier ceilings hold for every accepted input and that
 * every rejected input produces the coded validation error.
 *
 * <p>Acceptance criteria covered:
 * <ul>
 *   <li>T1 never exceeds 1.5 under any accepted multiplier.</li>
 *   <li>T2 never exceeds 4.0 and T3 never exceeds 8.0 under any accepted multiplier.</li>
 *   <li>Negative, NaN, infinite and null multipliers raise {@link WeightValidationException}.</li>
 *   <li>Tier order T3 &gt; T2 &gt; T1 holds at every accepted multiplier.</li>
 *   <li>Identical inputs produce bit-identical results.</li>
 * </ul>
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The accepted multiplier matrix. Deliberately includes values the brief never
     * enumerated: 0, 1.5, 2, 10, 1e6 and a subnormal positive value.
     */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(
                0.0d,
                1.0d,
                1.5d,
                2.0d,
                10.0d,
                1_000_000.0d,
                Double.MIN_VALUE,
                Double.MAX_VALUE);
    }

    /**
     * The rejected multiplier matrix: negative, NaN, both infinities and null.
     */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(
                -1.0d,
                -0.0001d,
                -1_000_000.0d,
                Double.NaN,
                Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY,
                null);
    }

    @ParameterizedTest(name = "T1 ceiling holds for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 never exceeds its hard ceiling of 1.5")
    void t1NeverExceedsHardCeiling(double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);

        assertTrue(result <= Tier.T1.ceiling(),
                "T1 effective weight " + result + " exceeded hard ceiling " + Tier.T1.ceiling()
                        + " for multiplier " + multiplier);
        assertTrue(result >= 0.0d,
                "T1 effective weight must never be negative, got " + result);
    }

    @ParameterizedTest(name = "T2 ceiling holds for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 never exceeds its ceiling of 4.0")
    void t2NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);

        assertTrue(result <= Tier.T2.ceiling(),
                "T2 effective weight " + result + " exceeded ceiling " + Tier.T2.ceiling()
                        + " for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 ceiling holds for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 never exceeds its ceiling of 8.0")
    void t3NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);

        assertTrue(result <= Tier.T3.ceiling(),
                "T3 effective weight " + result + " exceeded ceiling " + Tier.T3.ceiling()
                        + " for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "rejected multiplier={0} raises coded error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("Malformed multipliers raise the coded validation error")
    void malformedMultipliersAreRejected(Double multiplier) {
        WeightValidationException error = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier),
                "multiplier " + multiplier + " must be rejected, not silently clamped");

        assertEquals("multiplier", error.field(),
                "rejection must be coded against the multiplier field");
    }

    @Test
    @DisplayName("A null tier raises the coded validation error")
    void nullTierIsRejected() {
        WeightValidationException error = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));

        assertEquals("tier", error.field());
    }

    @ParameterizedTest(name = "tier order holds for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 > T2 > T1 at every accepted multiplier")
    void tierOrderIsStrict(double multiplier) {
        double t1 = calculator.compute(Tier.T1, multiplier);
        double t2 = calculator.compute(Tier.T2, multiplier);
        double t3 = calculator.compute(Tier.T3, multiplier);

        assertTrue(t3 > t2,
                "T3 (" + t3 + ") must be strictly greater than T2 (" + t2
                        + ") for multiplier " + multiplier);
        assertTrue(t2 > t1,
                "T2 (" + t2 + ") must be strictly greater than T1 (" + t1
                        + ") for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "determinism holds for multiplier={0}")
    @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
    @DisplayName("Identical inputs produce bit-identical results")
    void computationIsDeterministic(double multiplier) {
        for (Tier tier : Tier.values()) {
            double first = calculator.compute(tier, multiplier);
            double second = calculator.compute(tier, multiplier);

            assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                    "non-deterministic result for " + tier + " at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("The clamp is exact at the T1 boundary")
    void t1BoundaryIsExact() {
        // base 1.0 * 1.5 = 1.5, exactly the ceiling: must be accepted, not rejected.
        assertEquals(1.5d, calculator.compute(Tier.T1, 1.5d), 0.0d);
        // base 1.0 * 2.0 = 2.0, above the ceiling: must clamp to exactly 1.5.
        assertEquals(1.5d, calculator.compute(Tier.T1, 2.0d), 0.0d);
    }
}
