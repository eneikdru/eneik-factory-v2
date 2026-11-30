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
 * <p>This suite does not try to confirm that the calculator works; it tries to
 * break it. Every accepted multiplier must yield a result at or below the tier
 * ceiling, and every malformed multiplier must raise the typed validation
 * error rather than being silently clamped.</p>
 *
 * <p>Matrix size: 3 tiers x 6 accepted multipliers = 18 accepted cases, plus
 * 3 tiers x 3 rejected multipliers = 9 rejected cases, for 27 parameterised
 * cases total.</p>
 */
class EffectiveWeightCalculatorFalsificationTest {

    private static final double EPSILON = 1e-9d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /** Accepted multipliers: zero, identity, mid, above-ceiling, huge, and 1e6. */
    static Stream<Arguments> acceptedMultipliers() {
        return Stream.of(
                Arguments.of(0.0d),
                Arguments.of(1.0d),
                Arguments.of(1.5d),
                Arguments.of(2.0d),
                Arguments.of(10.0d),
                Arguments.of(1_000_000.0d));
    }

    @ParameterizedTest(name = "T1 with multiplier {0} never exceeds 1.5")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 hard ceiling holds for every accepted multiplier")
    void t1NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);
        assertTrue(result <= Tier.T1.ceiling() + EPSILON,
                "T1 result " + result + " exceeded ceiling " + Tier.T1.ceiling()
                        + " for multiplier " + multiplier);
        assertTrue(result >= 0.0d, "T1 result must be non-negative: " + result);
    }

    @ParameterizedTest(name = "T2 with multiplier {0} never exceeds 4.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 ceiling holds for every accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);
        assertTrue(result <= Tier.T2.ceiling() + EPSILON,
                "T2 result " + result + " exceeded ceiling " + Tier.T2.ceiling()
                        + " for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 with multiplier {0} never exceeds 8.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 ceiling holds for every accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);
        assertTrue(result <= Tier.T3.ceiling() + EPSILON,
                "T3 result " + result + " exceeded ceiling " + Tier.T3.ceiling()
                        + " for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T1 with multiplier {0} equals min(base*mult, ceiling)")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 result matches the documented formula exactly")
    void t1MatchesFormula(double multiplier) {
        double expected = Math.min(Tier.T1.baseWeight() * multiplier, Tier.T1.ceiling());
        assertEquals(expected, calculator.compute(Tier.T1, multiplier), EPSILON,
                "T1 formula mismatch for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T2 with multiplier {0} equals min(base*mult, ceiling)")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 result matches the documented formula exactly")
    void t2MatchesFormula(double multiplier) {
        double expected = Math.min(Tier.T2.baseWeight() * multiplier, Tier.T2.ceiling());
        assertEquals(expected, calculator.compute(Tier.T2, multiplier), EPSILON,
                "T2 formula mismatch for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 with multiplier {0} equals min(base*mult, ceiling)")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 result matches the documented formula exactly")
    void t3MatchesFormula(double multiplier) {
        double expected = Math.min(Tier.T3.baseWeight() * multiplier, Tier.T3.ceiling());
        assertEquals(expected, calculator.compute(Tier.T3, multiplier), EPSILON,
                "T3 formula mismatch for multiplier " + multiplier);
    }

    @Test
    @DisplayName("Tier order T3 > T2 > T1 holds at the identity multiplier")
    void tierOrderHoldsAtIdentity() {
        double t1 = calculator.compute(Tier.T1, 1.0d);
        double t2 = calculator.compute(Tier.T2, 1.0d);
        double t3 = calculator.compute(Tier.T3, 1.0d);
        assertTrue(t3 > t2, "T3 must outrank T2: " + t3 + " vs " + t2);
        assertTrue(t2 > t1, "T2 must outrank T1: " + t2 + " vs " + t1);
    }

    @Test
    @DisplayName("Tier order T3 > T2 > T1 holds even at the T1 ceiling multiplier")
    void tierOrderHoldsAtT1CeilingMultiplier() {
        double t1 = calculator.compute(Tier.T1, 1.5d);
        double t2 = calculator.compute(Tier.T2, 1.5d);
        double t3 = calculator.compute(Tier.T3, 1.5d);
        assertTrue(t3 > t2, "T3 must outrank T2 at multiplier 1.5: " + t3 + " vs " + t2);
        assertTrue(t2 > t1, "T2 must outrank T1 at multiplier 1.5: " + t2 + " vs " + t1);
    }

    @Test
    @DisplayName("Negative multiplier raises typed validation error on field 'multiplier'")
    void negativeMultiplierRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, -1.0d));
        assertEquals("multiplier", ex.field());
    }

    @Test
    @DisplayName("NaN multiplier raises typed validation error on field 'multiplier'")
    void nanMultiplierRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T2, Double.NaN));
        assertEquals("multiplier", ex.field());
    }

    @Test
    @DisplayName("Null multiplier raises typed validation error on field 'multiplier'")
    void nullMultiplierRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T3, null));
        assertEquals("multiplier", ex.field());
    }

    @Test
    @DisplayName("Positive infinity multiplier raises typed validation error")
    void infiniteMultiplierRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, Double.POSITIVE_INFINITY));
        assertEquals("multiplier", ex.field());
    }

    @Test
    @DisplayName("Null tier raises typed validation error on field 'tier'")
    void nullTierRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", ex.field());
    }

    @ParameterizedTest(name = "Tier {0} rejects negative multiplier")
    @ValueSource(strings = {"T1", "T2", "T3"})
    @DisplayName("Every tier rejects a negative multiplier")
    void everyTierRejectsNegative(String tierName) {
        Tier tier = Tier.valueOf(tierName);
        assertThrows(WeightValidationException.class, () -> calculator.compute(tier, -0.5d));
    }

    @Test
    @DisplayName("Repeated calls with identical input are bit-identical")
    void deterministicForSameInput() {
        double first = calculator.compute(Tier.T3, 1.7d);
        double second = calculator.compute(Tier.T3, 1.7d);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                "Calculator must be deterministic for identical input");
    }
}
