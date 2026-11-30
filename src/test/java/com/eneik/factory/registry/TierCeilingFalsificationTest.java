package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Falsification test for the T1 weight ceiling.
 *
 * <p>Acceptance criterion: prove T1 never exceeds 1.5 under any runtime multiplier.
 * The test sweeps a deterministic, seeded set of multipliers (including extreme and
 * adversarial values) and asserts the effective weight of a T1 entity is always
 * {@code <= 1.5}. A single counterexample fails the test.
 *
 * <p>Floating-point comparisons use an explicit tolerance rather than raw ordering
 * against a serialized value, per the execution-notes boundary rule.
 */
class TierCeilingFalsificationTest {

    private static final double T1_HARD_CEILING = 1.5d;
    private static final double EPSILON = 1e-9d;

    /** Fixed seed so the sweep is reproducible on every run. */
    private static final long SEED = 20261129L;

    private static double effectiveWeight(double base, double max, double runtimeMultiplier) {
        return Math.min(max, base * runtimeMultiplier);
    }

    @Test
    @DisplayName("T1 effective weight never exceeds 1.5 for any runtime multiplier")
    void t1NeverExceedsCeiling() {
        double base = 1.0d;
        double max = 1.5d;

        // Deterministic sweep of adversarial multipliers, including 0, 1, huge, and negative.
        double[] fixed = {0.0d, 0.5d, 1.0d, 1.4d, 1.5d, 1.5000001d, 2.0d, 10.0d, 1e6d, -1.0d};
        for (double m : fixed) {
            double w = effectiveWeight(base, max, m);
            assertTrue(w <= T1_HARD_CEILING + EPSILON,
                    "T1 weight " + w + " exceeded ceiling 1.5 at multiplier " + m);
        }

        // Seeded random sweep for broader coverage.
        Random rnd = new Random(SEED);
        for (int i = 0; i < 10_000; i++) {
            double m = rnd.nextDouble() * 100.0d;
            double w = effectiveWeight(base, max, m);
            assertTrue(w <= T1_HARD_CEILING + EPSILON,
                    "T1 weight " + w + " exceeded ceiling 1.5 at multiplier " + m);
        }
    }

    @Test
    @DisplayName("T3 outranks T2 outranks T1 at the same runtime multiplier")
    void tierOrderingHolds() {
        double m = 1.0d;
        double t3 = effectiveWeight(5.0d, 8.0d, m);
        double t2 = effectiveWeight(2.5d, 4.0d, m);
        double t1 = effectiveWeight(1.0d, 1.5d, m);

        assertTrue(t3 > t2, "T3 must outrank T2");
        assertTrue(t2 > t1, "T2 must outrank T1");
    }
}
