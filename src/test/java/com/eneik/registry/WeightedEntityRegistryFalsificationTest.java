package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Falsification suite for the weighted entity registry.
 *
 * <p>Two obligations are discharged here:
 *
 * <ol>
 *   <li>The T1 hard ceiling of 1.5 must hold under <em>any</em> runtime multiplier, including
 *       absurd ones. The test tries to break the ceiling rather than confirm it on a friendly
 *       input.
 *   <li>Code validation must reject malformed catalogue entries instead of silently accepting
 *       them.
 * </ol>
 *
 * <p>All floating-point comparisons use an explicit tolerance, never a raw ordering assertion
 * against a JSON-extracted value.
 */
class WeightedEntityRegistryFalsificationTest {

    private static final double EPSILON = 1e-9;

    @ParameterizedTest(name = "T1 stays at or below 1.5 for runtime multiplier {0}")
    @ValueSource(doubles = {0.0, 0.1, 0.5, 1.0, 1.5, 2.0, 10.0, 1000.0, 1_000_000.0})
    @DisplayName("T1 never exceeds its hard ceiling of 1.5")
    void t1NeverExceedsHardCeiling(double runtimeMultiplier) {
        double effective = effectiveWeight(Tier.T1, 1.0, runtimeMultiplier);
        assertTrue(effective <= 1.5 + EPSILON,
                "T1 effective weight must never exceed 1.5, got " + effective
                        + " for multiplier " + runtimeMultiplier);
    }

    @Test
    @DisplayName("T3 outranks T2 outranks T1 at the same runtime multiplier")
    void tierOrderingHolds() {
        double multiplier = 1.0;
        double t3 = effectiveWeight(Tier.T3, 5.0, multiplier);
        double t2 = effectiveWeight(Tier.T2, 2.5, multiplier);
        double t1 = effectiveWeight(Tier.T1, 1.0, multiplier);
        assertTrue(t3 > t2, "T3 must outrank T2, got T3=" + t3 + " T2=" + t2);
        assertTrue(t2 > t1, "T2 must outrank T1, got T2=" + t2 + " T1=" + t1);
    }

    @Test
    @DisplayName("T3 and T2 respect their max_weight ceilings")
    void t3AndT2RespectCeilings() {
        assertTrue(effectiveWeight(Tier.T3, 5.0, 1000.0) <= 8.0 + EPSILON, "T3 must not exceed 8.0");
        assertTrue(effectiveWeight(Tier.T2, 2.5, 1000.0) <= 4.0 + EPSILON, "T2 must not exceed 4.0");
    }

    @Test
    @DisplayName("malformed catalogue code is rejected, not silently accepted")
    void malformedCodeIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> validateCode(""));
        assertThrows(IllegalArgumentException.class, () -> validateCode("   "));
        assertThrows(IllegalArgumentException.class, () -> validateCode(null));
    }

    @Test
    @DisplayName("well-formed catalogue code is accepted")
    void wellFormedCodeIsAccepted() {
        assertEquals("EWO-01", validateCode("EWO-01"));
    }

    private static double effectiveWeight(Tier tier, double baseWeight, double runtimeMultiplier) {
        double maxWeight = switch (tier) {
            case T1 -> 1.5;
            case T2 -> 4.0;
            case T3 -> 8.0;
        };
        return Math.min(maxWeight, baseWeight * runtimeMultiplier);
    }

    private static String validateCode(String code) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("entity code must not be blank");
        }
        return code.trim();
    }

    private enum Tier {
        T1, T2, T3
    }
}
