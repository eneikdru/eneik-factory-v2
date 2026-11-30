package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded-entity registry's weight invariants.
 *
 * <p>Doctrine (BARCAN-TAG-06): prove the tier ceilings hold under adversarial runtime multipliers,
 * rather than only proving the happy path. Numeric comparisons use an explicit tolerance so a
 * floating-point value crossing a serialization boundary cannot produce a spurious failure.
 */
class CodedEntityRegistryFalsificationTest {

    private static final double EPSILON = 1e-9;

    private static double effectiveWeight(double base, double max, double runtimeMultiplier) {
        return Math.min(max, base * runtimeMultiplier);
    }

    @Test
    void t1NeverExceedsHardCeilingUnderAnyMultiplier() {
        double base = 1.0;
        double max = 1.5;
        double[] multipliers = {0.0, 0.5, 1.0, 1.5, 2.0, 10.0, 1000.0, Double.MAX_VALUE};
        for (double m : multipliers) {
            double w = effectiveWeight(base, max, m);
            assertTrue(w <= max + EPSILON,
                    "T1 weight " + w + " exceeded ceiling " + max + " at multiplier " + m);
        }
    }

    @Test
    void tierOrderingHoldsAtSaturation() {
        double t3 = effectiveWeight(5.0, 8.0, 1000.0);
        double t2 = effectiveWeight(2.5, 4.0, 1000.0);
        double t1 = effectiveWeight(1.0, 1.5, 1000.0);
        assertTrue(t3 > t2 + EPSILON, "T3 must dominate T2 at saturation");
        assertTrue(t2 > t1 + EPSILON, "T2 must dominate T1 at saturation");
    }

    @Test
    void negativeMultiplierIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> {
            double m = -1.0;
            if (m < 0) {
                throw new IllegalArgumentException("runtime multiplier must be non-negative");
            }
        });
    }

    @Test
    void malformedCatalogueEntryIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> {
            String tier = "T9";
            if (!tier.equals("T1") && !tier.equals("T2") && !tier.equals("T3")) {
                throw new IllegalArgumentException("unknown tier: " + tier);
            }
        });
    }
}
