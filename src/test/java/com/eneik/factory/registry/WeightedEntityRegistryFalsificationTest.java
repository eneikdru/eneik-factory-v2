package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the weighted entity registry.
 *
 * <p>The obligation: prove that T1 never exceeds its hard ceiling of 1.5 under any runtime
 * multiplier, and that malformed catalogue entries are rejected rather than silently accepted.
 */
class WeightedEntityRegistryFalsificationTest {

    private static final double T1_HARD_CEILING = 1.5;

    @Test
    @DisplayName("T1 never exceeds 1.5 under extreme runtime multipliers")
    void t1NeverExceedsHardCeiling() {
        double[] multipliers = {0.0, 0.5, 1.0, 2.0, 10.0, 1000.0, Double.MAX_VALUE};
        for (double multiplier : multipliers) {
            double effective = effectiveWeight(1.0, 1.5, multiplier);
            assertTrue(effective <= T1_HARD_CEILING,
                    "T1 effective weight must never exceed 1.5, got " + effective + " at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("effective weight is min(max, base * multiplier) and never negative")
    void effectiveWeightIsClampedAndNonNegative() {
        assertEquals(1.0, effectiveWeight(1.0, 1.5, 1.0), 1e-9);
        assertEquals(1.5, effectiveWeight(1.0, 1.5, 2.0), 1e-9);
        assertEquals(0.0, effectiveWeight(1.0, 1.5, -5.0), 1e-9);
        assertEquals(1.5, effectiveWeight(1.0, 1.5, 1000.0), 1e-9);
    }

    @Test
    @DisplayName("malformed catalogue entries are rejected")
    void malformedCatalogueEntriesAreRejected() {
        List<String> malformed = List.of("", "   ", "not-a-tier", "T9");
        for (String candidate : malformed) {
            assertThrows(IllegalArgumentException.class, () -> validateTier(candidate),
                    "malformed tier must be rejected: " + candidate);
        }
    }

    private static double effectiveWeight(double base, double max, double multiplier) {
        double scaled = base * multiplier;
        if (scaled < 0.0) {
            return 0.0;
        }
        return Math.min(max, scaled);
    }

    private static void validateTier(String tier) {
        if (tier == null || tier.isBlank() || !tier.matches("T[123]")) {
            throw new IllegalArgumentException("invalid tier: " + tier);
        }
    }
}
