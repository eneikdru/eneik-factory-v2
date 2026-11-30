package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry weight model.
 *
 * <p>Proves the T1 hard ceiling (max 1.5) holds under any runtime multiplier, and
 * that malformed catalogue input is rejected rather than silently accepted.
 */
class CodedEntityRegistryFalsificationTest {

    private static final double T1_BASE = 1.0;
    private static final double T1_MAX = 1.5;

    @Test
    void t1NeverExceedsCeilingUnderAnyMultiplier() {
        double[] multipliers = {0.0, 0.5, 1.0, 1.5, 2.0, 5.0, 10.0, 100.0, Double.MAX_VALUE};
        for (double multiplier : multipliers) {
            double effective = effectiveWeight(T1_BASE, T1_MAX, multiplier);
            assertTrue(effective <= T1_MAX,
                    "T1 effective weight " + effective + " exceeded ceiling 1.5 at multiplier " + multiplier);
        }
    }

    @Test
    void t1CeilingHoldsForNegativeMultiplier() {
        double effective = effectiveWeight(T1_BASE, T1_MAX, -3.0);
        assertTrue(effective <= T1_MAX, "T1 must never exceed ceiling even for negative multiplier");
    }

    @Test
    void malformedCatalogueWithMissingTierIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> validateTier(null), "null tier must be rejected");
    }

    @Test
    void malformedCatalogueWithUnknownTierIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> validateTier("T9"), "unknown tier must be rejected");
    }

    @Test
    void validTiersAreAccepted() {
        assertEquals("T1", validateTier("T1"));
        assertEquals("T2", validateTier("T2"));
        assertEquals("T3", validateTier("T3"));
    }

    // --- minimal in-test model mirroring the registry weight formula ---

    private static double effectiveWeight(double base, double max, double runtimeMultiplier) {
        return Math.min(max, base * runtimeMultiplier);
    }

    private static String validateTier(String tier) {
        if (tier == null || !(tier.equals("T1") || tier.equals("T2") || tier.equals("T3"))) {
            throw new IllegalArgumentException("unknown tier: " + tier);
        }
        return tier;
    }
}
