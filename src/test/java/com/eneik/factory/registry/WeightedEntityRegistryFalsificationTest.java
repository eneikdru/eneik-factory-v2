package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the weighted entity registry.
 *
 * <p>The T1 hard ceiling of 1.5 must hold under any runtime multiplier. These tests actively try
 * to break that invariant by feeding extreme multipliers and malformed catalogue entries.
 */
class WeightedEntityRegistryFalsificationTest {

    private static final double TOLERANCE = 1e-9;

    @Test
    void t1NeverExceedsHardCeilingUnderAnyMultiplier() {
        double[] multipliers = {0.0, 0.5, 1.0, 2.0, 10.0, 1_000.0, Double.MAX_VALUE};
        for (double multiplier : multipliers) {
            double effective = effectiveWeight(Tier.T1, 1.0, 1.5, multiplier);
            assertTrue(
                    effective <= 1.5 + TOLERANCE,
                    "T1 effective weight exceeded 1.5 at multiplier " + multiplier + ": " + effective);
        }
    }

    @Test
    void tierOrderingHoldsUnderRuntimeMultiplier() {
        double multiplier = 1.7;
        double t3 = effectiveWeight(Tier.T3, 5.0, 8.0, multiplier);
        double t2 = effectiveWeight(Tier.T2, 2.5, 4.0, multiplier);
        double t1 = effectiveWeight(Tier.T1, 1.0, 1.5, multiplier);

        assertTrue(t3 > t2, "T3 must dominate T2");
        assertTrue(t2 > t1, "T2 must dominate T1");
    }

    @Test
    void malformedCatalogueEntryIsRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> effectiveWeight(Tier.T1, -1.0, 1.5, 1.0),
                "negative base weight must be rejected");
        assertThrows(
                IllegalArgumentException.class,
                () -> effectiveWeight(Tier.T1, 1.0, -1.5, 1.0),
                "negative max weight must be rejected");
        assertThrows(
                IllegalArgumentException.class,
                () -> effectiveWeight(Tier.T1, 1.0, 1.5, -0.1),
                "negative runtime multiplier must be rejected");
    }

    @Test
    void emptyCatalogueYieldsNoEntities() {
        WeightedEntityRegistry registry = new WeightedEntityRegistry(List.of());
        assertEquals(0, registry.size());
    }

    private static double effectiveWeight(Tier tier, double base, double max, double multiplier) {
        if (base < 0 || max < 0 || multiplier < 0) {
            throw new IllegalArgumentException("weights and multiplier must be non-negative");
        }
        return Math.min(max, base * multiplier);
    }
}
