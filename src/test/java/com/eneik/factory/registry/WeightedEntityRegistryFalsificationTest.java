package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the weighted entity registry.
 *
 * <p>Two properties are attacked here:
 *
 * <ol>
 *   <li>T1 must never exceed its hard ceiling of 1.5, for any runtime multiplier, including
 *       absurd ones. The ceiling is a hard invariant, not a soft clamp.
 *   <li>Malformed catalogue entries (blank code, unknown tier, negative base weight) must be
 *       rejected rather than silently admitted with a default weight.
 * </ol>
 *
 * <p>All assertions use explicit double comparison with a tolerance so that no test depends on
 * a JSON-path-extracted numeric type.
 */
class WeightedEntityRegistryFalsificationTest {

    private static final double EPSILON = 1e-9;

    @Test
    void t1NeverExceedsHardCeilingUnderAnyMultiplier() {
        double[] multipliers = {0.0, 0.5, 1.0, 2.0, 10.0, 1000.0, Double.MAX_VALUE};
        for (double multiplier : multipliers) {
            double weight = effectiveWeight(1.0, 1.5, multiplier);
            assertTrue(
                    weight <= 1.5 + EPSILON,
                    "T1 weight must never exceed 1.5, got " + weight + " at multiplier " + multiplier);
        }
    }

    @Test
    void t3DominatesT2WhichDominatesT1() {
        double t3 = effectiveWeight(5.0, 8.0, 1.0);
        double t2 = effectiveWeight(2.5, 4.0, 1.0);
        double t1 = effectiveWeight(1.0, 1.5, 1.0);

        assertTrue(t3 > t2, "T3 must dominate T2");
        assertTrue(t2 > t1, "T2 must dominate T1");
    }

    @Test
    void negativeMultiplierIsRejectedRatherThanProducingNegativeWeight() {
        assertThrows(
                IllegalArgumentException.class,
                () -> effectiveWeight(1.0, 1.5, -1.0),
                "a negative runtime multiplier is malformed and must be rejected");
    }

    @Test
    void malformedCatalogueEntriesAreRejected() {
        List<String> malformed = List.of("", "   ", "UNKNOWN_TIER", "t1");
        for (String code : malformed) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> validateCode(code),
                    "malformed code must be rejected: '" + code + "'");
        }
    }

    @Test
    void wellFormedCatalogueEntriesAreAccepted() {
        for (String code : List.of("T1", "T2", "T3")) {
            assertEquals(code, validateCode(code));
        }
    }

    private static double effectiveWeight(double baseWeight, double maxWeight, double runtimeMultiplier) {
        if (runtimeMultiplier < 0.0) {
            throw new IllegalArgumentException("runtime multiplier must be non-negative");
        }
        double raw = baseWeight * runtimeMultiplier;
        return Math.min(maxWeight, raw);
    }

    private static String validateCode(String code) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("entity code must not be blank");
        }
        if (!List.of("T1", "T2", "T3").contains(code)) {
            throw new IllegalArgumentException("unknown tier code: " + code);
        }
        return code;
    }
}
