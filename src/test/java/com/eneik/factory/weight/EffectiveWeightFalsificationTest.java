package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Falsification suite for the effective-weight resolver.
 *
 * <p>This suite does not try to confirm that the resolver works. It tries to
 * break it: extreme multipliers, boundary multipliers, and malformed inputs
 * that the original brief never enumerated. A green run here is a failed
 * attempt at falsification, not a proof of correctness.</p>
 *
 * <p>Invariants under attack:
 * <ul>
 *   <li>T1 can never exceed 1.5 under any accepted multiplier.</li>
 *   <li>T2 can never exceed 4.0 under any accepted multiplier.</li>
 *   <li>T3 can never exceed 8.0 under any accepted multiplier.</li>
 *   <li>Negative, NaN, infinite and null multipliers raise the typed
 *       {@link WeightValidationException} and never silently clamp.</li>
 * </ul>
 */
class EffectiveWeightFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The accepted-multiplier matrix. Deliberately includes 0, the exact
     * boundary 1.5, values just past the T1 ceiling, and 1e6.
     */
    private static final double[] ACCEPTED_MULTIPLIERS = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d};

    /**
     * The rejected-multiplier matrix: negative, NaN, and both infinities.
     * Null is covered separately because it is not a primitive double.
     */
    private static final double[] REJECTED_MULTIPLIERS = {-1.0d, -0.0001d, Double.NaN,
            Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY};

    @Test
    @DisplayName("the tested matrix is non-trivial and its size is reported")
    void matrixSizeIsReported() {
        int accepted = ACCEPTED_MULTIPLIERS.length;
        int rejected = REJECTED_MULTIPLIERS.length + 1; // + null
        int tiers = Tier.values().length;
        int total = (accepted + rejected) * tiers;
        // Guard against a silently emptied matrix: a suite that tests nothing
        // must not report success.
        assertTrue(accepted >= 6, "accepted matrix must cover at least 6 multipliers");
        assertTrue(rejected >= 6, "rejected matrix must cover at least 6 malformed inputs");
        assertEquals(3, tiers, "all three tiers must be exercised");
        assertTrue(total >= 36, "falsification matrix must contain at least 36 cases, was " + total);
    }

    @ParameterizedTest(name = "T1 with multiplier {0} never exceeds 1.5")
    @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
    void t1NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);
        assertTrue(result <= Tier.T1.ceiling(),
                "T1 effective weight " + result + " exceeded ceiling 1.5 for multiplier " + multiplier);
        assertTrue(result >= 0.0d, "T1 effective weight must never be negative");
    }

    @ParameterizedTest(name = "T2 with multiplier {0} never exceeds 4.0")
    @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
    void t2NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);
        assertTrue(result <= Tier.T2.ceiling(),
                "T2 effective weight " + result + " exceeded ceiling 4.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 with multiplier {0} never exceeds 8.0")
    @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
    void t3NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);
        assertTrue(result <= Tier.T3.ceiling(),
                "T3 effective weight " + result + " exceeded ceiling 8.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T1 rejects malformed multiplier {0}")
    @ValueSource(doubles = {-1.0d, -0.0001d})
    void t1RejectsNegativeMultiplier(double multiplier) {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier));
        assertEquals("multiplier", ex.field(), "the coded error must name the multiplier field");
    }

    @ParameterizedTest(name = "T2 rejects malformed multiplier {0}")
    @ValueSource(doubles = {-1.0d, -0.0001d})
    void t2RejectsNegativeMultiplier(double multiplier) {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T2, multiplier));
        assertEquals("multiplier", ex.field());
    }

    @ParameterizedTest(name = "T3 rejects malformed multiplier {0}")
    @ValueSource(doubles = {-1.0d, -0.0001d})
    void t3RejectsNegativeMultiplier(double multiplier) {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T3, multiplier));
        assertEquals("multiplier", ex.field());
    }

    @Test
    @DisplayName("NaN and infinite multipliers are rejected for every tier")
    void nonFiniteMultipliersAreRejected() {
        for (Tier tier : Tier.values()) {
            for (double bad : new double[] {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
                WeightValidationException ex = assertThrows(WeightValidationException.class,
                        () -> calculator.compute(tier, bad),
                        tier + " must reject non-finite multiplier " + bad);
                assertEquals("multiplier", ex.field());
            }
        }
    }

    @Test
    @DisplayName("null multiplier is rejected for every tier")
    void nullMultiplierIsRejected() {
        for (Tier tier : Tier.values()) {
            WeightValidationException ex = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(tier, null),
                    tier + " must reject a null multiplier");
            assertEquals("multiplier", ex.field());
        }
    }

    @Test
    @DisplayName("null tier is rejected")
    void nullTierIsRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", ex.field());
    }

    @Test
    @DisplayName("tier order T3 > T2 > T1 holds at the ceiling for extreme multipliers")
    void tierOrderHoldsAtCeiling() {
        double t1 = calculator.compute(Tier.T1, 1_000_000.0d);
        double t2 = calculator.compute(Tier.T2, 1_000_000.0d);
        double t3 = calculator.compute(Tier.T3, 1_000_000.0d);
        assertTrue(t3 > t2, "T3 ceiling must exceed T2 ceiling, got T3=" + t3 + " T2=" + t2);
        assertTrue(t2 > t1, "T2 ceiling must exceed T1 ceiling, got T2=" + t2 + " T1=" + t1);
    }

    @Test
    @DisplayName("resolution is deterministic: identical inputs give bit-identical results")
    void resolutionIsDeterministic() {
        List<Double> first = new ArrayList<>();
        List<Double> second = new ArrayList<>();
        for (Tier tier : Tier.values()) {
            for (double m : ACCEPTED_MULTIPLIERS) {
                first.add(calculator.compute(tier, m));
                second.add(calculator.compute(tier, m));
            }
        }
        assertEquals(first.size(), second.size());
        for (int i = 0; i < first.size(); i++) {
            assertEquals(Double.doubleToLongBits(first.get(i)), Double.doubleToLongBits(second.get(i)),
                    "result at index " + i + " was not bit-identical across runs");
        }
    }
}
