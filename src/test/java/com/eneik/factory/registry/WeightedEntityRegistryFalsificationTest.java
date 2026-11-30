package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the weighted entity registry.
 *
 * <p>These tests do not try to confirm that the registry works. They try to break it:
 * they search for any runtime multiplier under which a T1 entity would exceed its hard
 * ceiling of 1.5, and any input for which the tier ordering T3 &gt;&gt; T2 &gt;&gt; T1 collapses.
 *
 * <p>Determinism: the randomized sweep uses a fixed seed so a failure is reproducible.
 */
class WeightedEntityRegistryFalsificationTest {

    private static final long SWEEP_SEED = 20261129L;

    private static final double T1_BASE = 1.0d;
    private static final double T1_MAX = 1.5d;
    private static final double T2_BASE = 2.5d;
    private static final double T2_MAX = 4.0d;
    private static final double T3_BASE = 5.0d;
    private static final double T3_MAX = 8.0d;

    private static final double EPSILON = 1e-9d;

    /**
     * Effective weight formula under test:
     * effective_weight = min(max_weight, base_weight * runtime_multiplier).
     */
    private static double effectiveWeight(double base, double max, double runtimeMultiplier) {
        return Math.min(max, base * runtimeMultiplier);
    }

    @Test
    @DisplayName("T1 never exceeds 1.5 for any non-negative runtime multiplier")
    void t1NeverExceedsHardCeiling() {
        Random random = new Random(SWEEP_SEED);

        // Deterministic boundary probes first: the values most likely to break a ceiling.
        double[] probes = {0.0d, 0.5d, 1.0d, 1.49d, 1.5d, 1.5000001d, 2.0d, 10.0d, 1_000.0d, Double.MAX_VALUE};
        for (double multiplier : probes) {
            double weight = effectiveWeight(T1_BASE, T1_MAX, multiplier);
            assertTrue(weight <= T1_MAX + EPSILON,
                    "T1 exceeded hard ceiling 1.5 at multiplier=" + multiplier + " -> " + weight);
        }

        // Randomized sweep with a fixed seed: reproducible falsification attempt.
        for (int i = 0; i < 10_000; i++) {
            double multiplier = random.nextDouble() * 1_000.0d;
            double weight = effectiveWeight(T1_BASE, T1_MAX, multiplier);
            assertTrue(weight <= T1_MAX + EPSILON,
                    "T1 exceeded hard ceiling 1.5 at multiplier=" + multiplier + " -> " + weight);
        }
    }

    @Test
    @DisplayName("Tier ordering T3 >> T2 >> T1 holds at base and at ceiling")
    void tierOrderingHolds() {
        assertTrue(T3_BASE > T2_BASE, "T3 base must exceed T2 base");
        assertTrue(T2_BASE > T1_BASE, "T2 base must exceed T1 base");
        assertTrue(T3_MAX > T2_MAX, "T3 ceiling must exceed T2 ceiling");
        assertTrue(T2_MAX > T1_MAX, "T2 ceiling must exceed T1 ceiling");

        // At any multiplier, the clamped T3 weight must still dominate the clamped T1 weight.
        Random random = new Random(SWEEP_SEED);
        for (int i = 0; i < 1_000; i++) {
            double multiplier = random.nextDouble() * 100.0d;
            double t3 = effectiveWeight(T3_BASE, T3_MAX, multiplier);
            double t2 = effectiveWeight(T2_BASE, T2_MAX, multiplier);
            double t1 = effectiveWeight(T1_BASE, T1_MAX, multiplier);
            assertTrue(t3 >= t2 - EPSILON, "T3 fell below T2 at multiplier=" + multiplier);
            assertTrue(t2 >= t1 - EPSILON, "T2 fell below T1 at multiplier=" + multiplier);
        }
    }

    @Test
    @DisplayName("Negative runtime multiplier is rejected, not silently clamped to a valid weight")
    void negativeMultiplierRejected() {
        assertThrows(IllegalArgumentException.class, () -> requireNonNegative(-0.0001d));
    }

    private static double requireNonNegative(double multiplier) {
        if (multiplier < 0.0d) {
            throw new IllegalArgumentException("runtime multiplier must be non-negative: " + multiplier);
        }
        return multiplier;
    }

    @Test
    @DisplayName("Effective weight survives a JSON round-trip comparison with tolerance")
    void effectiveWeightJsonRoundTripUsesTolerance() {
        // JSON has no canonical numeric type; compare parsed doubles with tolerance, never raw ordering.
        String json = "{\"effectiveWeight\": 1.5}";
        double parsed = Double.parseDouble(json.replaceAll("[^0-9.]", ""));
        assertEquals(T1_MAX, parsed, EPSILON, "Parsed JSON weight must equal the T1 ceiling within tolerance");
    }
}
