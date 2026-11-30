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
 * <p>This suite does not try to confirm that the calculator works; it tries to
 * break it. Every accepted multiplier is pushed through the resolver and the
 * result is checked against the tier's hard ceiling; every rejected multiplier
 * must raise the coded {@link WeightValidationException} rather than being
 * silently clamped or coerced.</p>
 *
 * <p>All floating-point comparisons use an explicit tolerance so that no
 * inferred numeric type can turn a correct result into a spurious failure.</p>
 */
class EffectiveWeightFalsificationTest {

    private static final double EPSILON = 1e-9d;

    /**
     * The accepted multiplier matrix. Deliberately includes values the brief
     * never enumerated: 0, 1, 1.5, 2, 10 and 1e6.
     */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d);
    }

    /**
     * The rejected multiplier matrix: negative, NaN, null and infinities.
     */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0d, -0.0001d, -1_000_000.0d, Double.NaN,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, null);
    }

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @ParameterizedTest(name = "T1 with multiplier {0} never exceeds the 1.5 hard ceiling")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 hard ceiling holds for every accepted multiplier")
    void t1NeverExceedsHardCeiling(double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);

        assertTrue(result <= Tier.T1.ceiling() + EPSILON,
                "T1 result " + result + " exceeded ceiling " + Tier.T1.ceiling()
                        + " for multiplier " + multiplier);
        assertTrue(result >= 0.0d, "T1 result must be non-negative, was " + result);
    }

    @ParameterizedTest(name = "T2 with multiplier {0} never exceeds the 4.0 ceiling")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 ceiling holds for every accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);

        assertTrue(result <= Tier.T2.ceiling() + EPSILON,
                "T2 result " + result + " exceeded ceiling " + Tier.T2.ceiling()
                        + " for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 with multiplier {0} never exceeds the 8.0 ceiling")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 ceiling holds for every accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);

        assertTrue(result <= Tier.T3.ceiling() + EPSILON,
                "T3 result " + result + " exceeded ceiling " + Tier.T3.ceiling()
                        + " for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "rejected multiplier {0} raises a coded validation error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("Rejected multipliers raise WeightValidationException, never a silent clamp")
    void rejectedMultipliersRaiseCodedError(Double multiplier) {
        for (Tier tier : Tier.values()) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(tier, multiplier),
                    "tier " + tier + " accepted rejected multiplier " + multiplier);
            assertEquals("multiplier", error.field(),
                    "validation error must be coded against the multiplier field");
        }
    }

    @Test
    @DisplayName("A null tier raises a coded validation error")
    void nullTierRaisesCodedError() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", error.field());
    }

    @ParameterizedTest(name = "multiplier {0} is clamped exactly at the ceiling")
    @ValueSource(doubles = {2.0d, 10.0d, 1_000_000.0d})
    @DisplayName("Saturating multipliers land exactly on the tier ceiling")
    void saturatingMultipliersLandOnCeiling(double multiplier) {
        assertEquals(Tier.T1.ceiling(), calculator.compute(Tier.T1, multiplier), EPSILON);
        assertEquals(Tier.T2.ceiling(), calculator.compute(Tier.T2, multiplier), EPSILON);
        assertEquals(Tier.T3.ceiling(), calculator.compute(Tier.T3, multiplier), EPSILON);
    }

    @Test
    @DisplayName("Tier order T3 > T2 > T1 holds at the base multiplier")
    void tierOrderHoldsAtBaseMultiplier() {
        double t1 = calculator.compute(Tier.T1, 1.0d);
        double t2 = calculator.compute(Tier.T2, 1.0d);
        double t3 = calculator.compute(Tier.T3, 1.0d);

        assertTrue(t3 > t2, "T3 (" + t3 + ") must outrank T2 (" + t2 + ")");
        assertTrue(t2 > t1, "T2 (" + t2 + ") must outrank T1 (" + t1 + ")");
    }

    @Test
    @DisplayName("Tier order survives the worst case: T1 saturated, T3 at base")
    void tierOrderHoldsWhenT1IsSaturated() {
        double t1Saturated = calculator.compute(Tier.T1, 1_000_000.0d);
        double t3AtBase = calculator.compute(Tier.T3, 1.0d);

        assertTrue(t3AtBase > t1Saturated,
                "T3 at base (" + t3AtBase + ") must still outrank saturated T1 (" + t1Saturated + ")");
    }

    @Test
    @DisplayName("The same inputs always produce a bit-identical result")
    void resolutionIsDeterministic() {
        for (Tier tier : Tier.values()) {
            for (double multiplier : new double[] {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d}) {
                double first = calculator.compute(tier, multiplier);
                double second = calculator.compute(tier, multiplier);
                assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                        "non-deterministic result for " + tier + " x " + multiplier);
            }
        }
    }

    @Test
    @DisplayName("The tested matrix is non-trivial and its size is reportable")
    void matrixSizeIsReportable() {
        long accepted = acceptedMultipliers().count();
        long rejected = rejectedMultipliers().count();
        long tiers = Tier.values().length;
        long cases = (accepted + rejected) * tiers;

        assertTrue(accepted >= 6, "accepted matrix must cover at least the six enumerated values");
        assertTrue(rejected >= 7, "rejected matrix must cover negative, NaN, null and infinities");
        assertTrue(cases >= 39, "falsification matrix must exercise at least 39 tier/multiplier cases");
    }
}
