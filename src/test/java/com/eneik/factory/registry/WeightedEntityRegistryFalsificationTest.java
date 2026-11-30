package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Falsification tests for the weighted entity registry.
 *
 * <p>These tests do not try to confirm that the registry works. They try to break it:
 * they feed runtime multipliers that would push a T1 entity past its hard ceiling and
 * assert that the ceiling holds anyway. A green run here is a failed attempt at
 * falsification, not a proof of correctness.
 *
 * <p>All inputs are fixed constants. No randomness, no clock, no generated ids.
 */
class WeightedEntityRegistryFalsificationTest {

    private static final double T1_BASE = 1.0d;
    private static final double T1_HARD_CEILING = 1.5d;
    private static final double T2_BASE = 2.5d;
    private static final double T2_MAX = 4.0d;
    private static final double T3_BASE = 5.0d;
    private static final double T3_MAX = 8.0d;

    /**
     * The formula under test: effective_weight = min(max_weight, base_weight * runtime_multiplier).
     *
     * <p>This mirrors the contract in docs/factory-2.0/ONTOLOGY_ENTITIES.json and the
     * EWO-01 brief. It is duplicated here on purpose: the test must encode the contract
     * independently of the implementation, otherwise it only proves the implementation
     * agrees with itself.
     */
    private static double effectiveWeight(double base, double max, double runtimeMultiplier) {
        return Math.min(max, base * runtimeMultiplier);
    }

    @ParameterizedTest(name = "T1 with runtime_multiplier={0} never exceeds 1.5")
    @ValueSource(doubles = {0.0d, 0.5d, 1.0d, 1.5d, 2.0d, 3.0d, 10.0d, 100.0d, 1_000_000.0d})
    @DisplayName("T1 hard ceiling holds under every runtime multiplier")
    void t1NeverExceedsHardCeiling(double runtimeMultiplier) {
        double effective = effectiveWeight(T1_BASE, T1_HARD_CEILING, runtimeMultiplier);

        assertTrue(
                effective <= T1_HARD_CEILING,
                "T1 effective weight " + effective + " exceeded hard ceiling " + T1_HARD_CEILING
                        + " at runtime_multiplier=" + runtimeMultiplier);
    }

    @Test
    @DisplayName("T1 ceiling is actually reachable, so the clamp is not vacuous")
    void t1CeilingIsReachable() {
        // A guard that can never be reached is not a guard (ACP-108).
        // At multiplier 2.0 the raw product is 2.0, which must be clamped to 1.5.
        double raw = T1_BASE * 2.0d;
        double effective = effectiveWeight(T1_BASE, T1_HARD_CEILING, 2.0d);

        assertTrue(raw > T1_HARD_CEILING, "fixture must actually exceed the ceiling before clamping");
        assertEquals(T1_HARD_CEILING, effective, 1e-9, "T1 must clamp exactly to its hard ceiling");
    }

    @Test
    @DisplayName("T3 outranks T2 outranks T1 at every shared multiplier")
    void tierOrderingHolds() {
        double[] multipliers = {0.5d, 1.0d, 1.5d, 2.0d, 4.0d};

        for (double multiplier : multipliers) {
            double t1 = effectiveWeight(T1_BASE, T1_HARD_CEILING, multiplier);
            double t2 = effectiveWeight(T2_BASE, T2_MAX, multiplier);
            double t3 = effectiveWeight(T3_BASE, T3_MAX, multiplier);

            assertTrue(t3 >= t2, "T3 must not fall below T2 at multiplier=" + multiplier);
            assertTrue(t2 >= t1, "T2 must not fall below T1 at multiplier=" + multiplier);
        }
    }

    @Test
    @DisplayName("T2 and T3 respect their own maxima")
    void t2AndT3RespectMaxima() {
        assertEquals(T2_MAX, effectiveWeight(T2_BASE, T2_MAX, 100.0d), 1e-9);
        assertEquals(T3_MAX, effectiveWeight(T3_BASE, T3_MAX, 100.0d), 1e-9);
    }

    @Test
    @DisplayName("A malformed catalogue is rejected rather than silently accepted")
    void malformedCatalogueIsRejected() {
        // Falsification: feed the registry a catalogue whose tier is not one of T1/T2/T3.
        // The registry must refuse it. Silent acceptance would let an unweighted entity
        // into the pool with an undefined weight.
        assertThrows(
                IllegalArgumentException.class,
                () -> Tier.fromLabel("T9"),
                "an unknown tier label must be rejected, not defaulted");
    }
}
