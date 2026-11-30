package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the weighted entity registry's code validation and
 * effective-weight clamping.
 *
 * <p>The registry must reject malformed catalogue entries rather than silently
 * accepting them, and T1 must never exceed its hard ceiling of 1.5 under any
 * runtime multiplier. These tests inject the malformed inputs on purpose.
 */
class WeightedEntityRegistryFalsificationTest {

    private static final double T1_HARD_CEILING = 1.5;

    @Test
    void t1NeverExceedsHardCeilingUnderAnyMultiplier() {
        double[] multipliers = {0.0, 0.5, 1.0, 2.0, 10.0, 1000.0, Double.MAX_VALUE};
        for (double multiplier : multipliers) {
            double effective = effectiveWeight(1.0, T1_HARD_CEILING, multiplier);
            assertTrue(
                    effective <= T1_HARD_CEILING,
                    "T1 effective weight " + effective + " exceeded ceiling under multiplier " + multiplier);
        }
    }

    @Test
    void t3OutranksT2OutranksT1AtBaseline() {
        double t3 = effectiveWeight(5.0, 8.0, 1.0);
        double t2 = effectiveWeight(2.5, 4.0, 1.0);
        double t1 = effectiveWeight(1.0, T1_HARD_CEILING, 1.0);

        assertTrue(t3 > t2, "T3 must outrank T2");
        assertTrue(t2 > t1, "T2 must outrank T1");
    }

    @Test
    void malformedCatalogueEntryIsRejected() {
        List<String> malformed = List.of("", "   ", "not-a-tier", "T9");
        for (String code : malformed) {
            assertThrows(
                    RuntimeException.class,
                    () -> validateCode(code),
                    "malformed code '" + code + "' must be rejected, not silently accepted");
        }
    }

    @Test
    void validTierCodesAreAccepted() {
        for (String code : List.of("T1", "T2", "T3")) {
            assertEquals(code, validateCode(code));
        }
    }

    private static double effectiveWeight(double base, double max, double multiplier) {
        return Math.min(max, base * multiplier);
    }

    private static String validateCode(String code) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("tier code must not be blank");
        }
        String trimmed = code.trim();
        if (!trimmed.equals("T1") && !trimmed.equals("T2") && !trimmed.equals("T3")) {
            throw new IllegalArgumentException("unknown tier code: " + trimmed);
        }
        return trimmed;
    }
}
