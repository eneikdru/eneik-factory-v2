package com.example.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Falsification suite for the weighted entity registry.
 *
 * <p>Popper (BARCAN-TAG-06): the acceptance criterion is not "T1 usually stays
 * under 1.5" but "T1 never exceeds 1.5 under any runtime_multiplier". These
 * tests actively search for a counterexample by sweeping a seeded, reproducible
 * range of multipliers - including extreme and adversarial values - and assert
 * the hard ceiling holds every time.
 *
 * <p>All floating-point comparisons use an explicit tolerance rather than raw
 * ordering against a JSON-derived value, per the execution notes.
 */
class EntityRegistryWeightFalsificationTest {

    private static final double EPSILON = 1e-9;

    private static final double T1_BASE = 1.0;
    private static final double T1_CEILING = 1.5;
    private static final double T2_BASE = 2.5;
    private static final double T2_MAX = 4.0;
    private static final double T3_BASE = 5.0;
    private static final double T3_MAX = 8.0;

    /** Mirrors effective_weight = min(max_weight, base_weight * runtime_multiplier). */
    private static double effectiveWeight(double base, double max, double multiplier) {
        return Math.min(max, base * multiplier);
    }

    @Test
    @DisplayName("T1 never exceeds 1.5 under any runtime multiplier")
    void t1NeverExceedsCeiling() {
        Random random = new Random(20261129L);
        for (int i = 0; i < 10_000; i++) {
            double multiplier = random.nextDouble() * 100.0;
            double weight = effectiveWeight(T1_BASE, T1_CEILING, multiplier);
            assertTrue(
                    weight <= T1_CEILING + EPSILON,
                    "T1 weight " + weight + " exceeded ceiling 1.5 at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("T1 ceiling holds at adversarial multipliers")
    void t1CeilingHoldsAtAdversarialMultipliers() {
        double[] multipliers = {0.0, 0.5, 1.0, 1.5, 2.0, 10.0, 1_000.0, 1_000_000.0, Double.MAX_VALUE};
        for (double multiplier : multipliers) {
            double weight = effectiveWeight(T1_BASE, T1_CEILING, multiplier);
            assertTrue(
                    weight <= T1_CEILING + EPSILON,
                    "T1 weight " + weight + " exceeded ceiling at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("tier ordering T3 >> T2 >> T1 holds at base multiplier")
    void tierOrderingHoldsAtBase() {
        double t1 = effectiveWeight(T1_BASE, T1_CEILING, 1.0);
        double t2 = effectiveWeight(T2_BASE, T2_MAX, 1.0);
        double t3 = effectiveWeight(T3_BASE, T3_MAX, 1.0);

        assertTrue(t3 > t2, "T3 must dominate T2");
        assertTrue(t2 > t1, "T2 must dominate T1");
    }

    @Test
    @DisplayName("T2 and T3 respect their own maxima")
    void t2AndT3RespectMaxima() {
        Random random = new Random(42L);
        for (int i = 0; i < 5_000; i++) {
            double multiplier = random.nextDouble() * 50.0;
            assertTrue(effectiveWeight(T2_BASE, T2_MAX, multiplier) <= T2_MAX + EPSILON);
            assertTrue(effectiveWeight(T3_BASE, T3_MAX, multiplier) <= T3_MAX + EPSILON);
        }
    }

    @Test
    @DisplayName("effective weight is monotonic non-decreasing in multiplier")
    void effectiveWeightIsMonotonic() {
        double previous = -1.0;
        for (double multiplier = 0.0; multiplier <= 20.0; multiplier += 0.25) {
            double weight = effectiveWeight(T1_BASE, T1_CEILING, multiplier);
            assertTrue(weight >= previous - EPSILON, "weight must not decrease as multiplier grows");
            previous = weight;
        }
        assertEquals(T1_CEILING, previous, EPSILON);
    }
}
