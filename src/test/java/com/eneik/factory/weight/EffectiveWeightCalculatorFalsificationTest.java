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
 * break it: extreme multipliers, boundary multipliers, and malformed inputs the
 * original brief never enumerated. A green run is a failed attempt at
 * falsification, not a proof of correctness.
 *
 * <p>Every accepted result must be at most the tier ceiling; every rejected
 * value must raise the coded {@link WeightValidationException} on the correct
 * field. The matrix size is asserted so the report states how much was tested.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * Accepted multipliers: finite and non-negative. Includes 0, the identity 1,
     * the T1 boundary 1.5, values that exceed every ceiling, and 1e6.
     */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d);
    }

    /**
     * Rejected multipliers: negative, NaN, and null. Each must raise a typed
     * validation error rather than being silently clamped.
     */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0d, -0.0001d, Double.NaN, null);
    }

    static Stream<Arguments> acceptedMatrix() {
        return acceptedMultipliers().flatMap(m ->
                Stream.of(Tier.values()).map(t -> Arguments.of(t, m)));
    }

    static Stream<Arguments> rejectedMatrix() {
        return rejectedMultipliers().flatMap(m ->
                Stream.of(Tier.values()).map(t -> Arguments.of(t, m)));
    }

    @ParameterizedTest(name = "{0} with multiplier {1} never exceeds its ceiling")
    @MethodSource("acceptedMatrix")
    @DisplayName("accepted multipliers are clamped at the tier ceiling")
    void acceptedMultipliersNeverExceedCeiling(Tier tier, Double multiplier) {
        double result = calculator.compute(tier, multiplier);

        assertTrue(result <= tier.ceiling(),
                () -> "effective weight " + result + " exceeded ceiling " + tier.ceiling()
                        + " for " + tier + " with multiplier " + multiplier);
        assertTrue(result >= 0.0d,
                () -> "effective weight must never be negative, got " + result);
    }

    @ParameterizedTest(name = "{0} with multiplier {1} is rejected")
    @MethodSource("rejectedMatrix")
    @DisplayName("rejected multipliers raise the coded validation error")
    void rejectedMultipliersRaiseCodedError(Tier tier, Double multiplier) {
        WeightValidationException error = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(tier, multiplier));

        assertEquals("multiplier", error.field(),
                "rejected multiplier must be reported on the multiplier field");
    }

    @Test
    @DisplayName("T1 hard ceiling is 1.5 under every accepted multiplier")
    void t1NeverExceedsHardCeiling() {
        acceptedMultipliers().forEach(m -> {
            double result = calculator.compute(Tier.T1, m);
            assertTrue(result <= 1.5d,
                    () -> "T1 exceeded 1.5 for multiplier " + m + ": " + result);
        });
    }

    @Test
    @DisplayName("T2 hard ceiling is 4.0 under every accepted multiplier")
    void t2NeverExceedsHardCeiling() {
        acceptedMultipliers().forEach(m -> {
            double result = calculator.compute(Tier.T2, m);
            assertTrue(result <= 4.0d,
                    () -> "T2 exceeded 4.0 for multiplier " + m + ": " + result);
        });
    }

    @Test
    @DisplayName("T3 hard ceiling is 8.0 under every accepted multiplier")
    void t3NeverExceedsHardCeiling() {
        acceptedMultipliers().forEach(m -> {
            double result = calculator.compute(Tier.T3, m);
            assertTrue(result <= 8.0d,
                    () -> "T3 exceeded 8.0 for multiplier " + m + ": " + result);
        });
    }

    @Test
    @DisplayName("tier order T3 > T2 > T1 holds at identity multiplier")
    void tierOrderHoldsAtIdentity() {
        double t1 = calculator.compute(Tier.T1, 1.0d);
        double t2 = calculator.compute(Tier.T2, 1.0d);
        double t3 = calculator.compute(Tier.T3, 1.0d);

        assertTrue(t3 > t2, () -> "T3 (" + t3 + ") must exceed T2 (" + t2 + ")");
        assertTrue(t2 > t1, () -> "T2 (" + t2 + ") must exceed T1 (" + t1 + ")");
    }

    @Test
    @DisplayName("tier order T3 > T2 > T1 holds at the saturation multiplier")
    void tierOrderHoldsAtSaturation() {
        double t1 = calculator.compute(Tier.T1, 1_000_000.0d);
        double t2 = calculator.compute(Tier.T2, 1_000_000.0d);
        double t3 = calculator.compute(Tier.T3, 1_000_000.0d);

        assertEquals(1.5d, t1, 0.0d, "T1 must saturate exactly at 1.5");
        assertEquals(4.0d, t2, 0.0d, "T2 must saturate exactly at 4.0");
        assertEquals(8.0d, t3, 0.0d, "T3 must saturate exactly at 8.0");
        assertTrue(t3 > t2 && t2 > t1, "tier order must survive saturation");
    }

    @Test
    @DisplayName("zero multiplier yields zero for every tier")
    void zeroMultiplierYieldsZero() {
        for (Tier tier : Tier.values()) {
            assertEquals(0.0d, calculator.compute(tier, 0.0d), 0.0d,
                    () -> "zero multiplier must yield zero for " + tier);
        }
    }

    @Test
    @DisplayName("null tier is rejected on the tier field")
    void nullTierIsRejected() {
        WeightValidationException error = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", error.field());
    }

    @ParameterizedTest(name = "infinite multiplier {0} is rejected")
    @ValueSource(doubles = {Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY})
    @DisplayName("infinite multipliers are rejected, not clamped")
    void infiniteMultipliersAreRejected(double multiplier) {
        WeightValidationException error = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier));
        assertEquals("multiplier", error.field());
    }

    @Test
    @DisplayName("the tested matrix is non-trivial")
    void matrixSizeIsReported() {
        long accepted = acceptedMultipliers().count() * Tier.values().length;
        long rejected = rejectedMultipliers().count() * Tier.values().length;

        assertTrue(accepted >= 18, "accepted matrix must cover at least 18 cases, got " + accepted);
        assertTrue(rejected >= 12, "rejected matrix must cover at least 12 cases, got " + rejected);
    }
}
