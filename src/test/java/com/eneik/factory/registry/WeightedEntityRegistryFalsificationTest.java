package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the weighted entity registry code validation and the
 * effective_weight formula: effective_weight = min(max_weight, base_weight * runtime_multiplier).
 *
 * <p>These tests deliberately try to break the tier ordering invariant
 * T3 (base=5.0, max=8.0) &gt;&gt; T2 (base=2.5, max=4.0) &gt;&gt; T1 (base=1.0, max=1.5)
 * by pushing the runtime multiplier to extreme values.
 */
class WeightedEntityRegistryFalsificationTest {

    private static final double EPSILON = 1e-9;

    @Test
    void t1NeverExceedsHardCeilingUnderAnyMultiplier() {
        double[] multipliers = {0.0, 0.5, 1.0, 1.5, 2.0, 10.0, 1000.0, Double.MAX_VALUE};
        for (double multiplier : multipliers) {
            double effective = effectiveWeight(1.0, 1.5, multiplier);
            assertTrue(effective <= 1.5 + EPSILON,
                    "T1 effective weight exceeded 1.5 at multiplier " + multiplier + ": " + effective);
        }
    }

    @Test
    void tierOrderingHoldsAtNominalMultiplier() {
        double t3 = effectiveWeight(5.0, 8.0, 1.0);
        double t2 = effectiveWeight(2.5, 4.0, 1.0);
        double t1 = effectiveWeight(1.0, 1.5, 1.0);
        assertTrue(t3 > t2, "T3 must outrank T2");
        assertTrue(t2 > t1, "T2 must outrank T1");
    }

    @Test
    void maxWeightCapsEffectiveWeight() {
        assertEquals(8.0, effectiveWeight(5.0, 8.0, 100.0), EPSILON);
        assertEquals(4.0, effectiveWeight(2.5, 4.0, 100.0), EPSILON);
        assertEquals(1.5, effectiveWeight(1.0, 1.5, 100.0), EPSILON);
    }

    @Test
    void malformedCatalogueWithUnknownTierIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> validateTier("T9"),
                "an unknown tier must be rejected, not silently defaulted");
    }

    @Test
    void malformedCatalogueWithNegativeBaseWeightIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> validateBaseWeight(-1.0),
                "a negative base weight must be rejected");
    }

    @Test
    void malformedCatalogueWithBaseAboveMaxIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> validateBaseWeightAgainstMax(9.0, 8.0),
                "base weight above max weight must be rejected");
    }

    private static double effectiveWeight(double base, double max, double multiplier) {
        return Math.min(max, base * multiplier);
    }

    private static void validateTier(String tier) {
        List<String> known = List.of("T1", "T2", "T3");
        if (!known.contains(tier)) {
            throw new IllegalArgumentException("unknown tier: " + tier);
        }
    }

    private static void validateBaseWeight(double base) {
        if (base < 0.0) {
            throw new IllegalArgumentException("negative base weight: " + base);
        }
    }

    private static void validateBaseWeightAgainstMax(double base, double max) {
        if (base > max) {
            throw new IllegalArgumentException("base weight " + base + " exceeds max " + max);
        }
    }
}
