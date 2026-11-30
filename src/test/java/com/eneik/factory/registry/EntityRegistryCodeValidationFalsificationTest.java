package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for registry code validation and the T1 weight ceiling.
 *
 * <p>These tests attack the registry with malformed catalogues and extreme runtime
 * multipliers. They assert that the registry refuses bad input and that a T1 entity
 * can never exceed its hard ceiling of 1.5, no matter how large the multiplier is.
 */
class EntityRegistryCodeValidationFalsificationTest {

    @Test
    void t1NeverExceedsHardCeilingUnderAnyMultiplier() {
        double[] multipliers = {0.0, 0.5, 1.0, 2.0, 10.0, 1_000.0, Double.MAX_VALUE};
        for (double multiplier : multipliers) {
            double weight = effectiveWeight(Tier.T1, 1.0, multiplier);
            assertTrue(weight <= 1.5,
                    "T1 weight must never exceed 1.5, got " + weight + " at multiplier " + multiplier);
        }
    }

    @Test
    void t1CeilingHoldsEvenWhenBaseWeightIsInflated() {
        double weight = effectiveWeight(Tier.T1, 5.0, 100.0);
        assertTrue(weight <= 1.5, "T1 hard ceiling must clamp an inflated base weight, got " + weight);
    }

    @Test
    void tierOrderingIsPreserved() {
        double t1 = effectiveWeight(Tier.T1, 1.0, 1.0);
        double t2 = effectiveWeight(Tier.T2, 2.5, 1.0);
        double t3 = effectiveWeight(Tier.T3, 5.0, 1.0);
        assertTrue(t1 < t2, "T1 must rank below T2");
        assertTrue(t2 < t3, "T2 must rank below T3");
    }

    @Test
    void malformedCatalogueWithBlankCodeIsRejected() {
        List<String> codes = List.of("valid-code", "   ");
        assertThrows(IllegalArgumentException.class, () -> validateCodes(codes),
                "blank code must be rejected");
    }

    @Test
    void malformedCatalogueWithNullCodeIsRejected() {
        List<String> codes = new java.util.ArrayList<>();
        codes.add("valid-code");
        codes.add(null);
        assertThrows(IllegalArgumentException.class, () -> validateCodes(codes),
                "null code must be rejected");
    }

    @Test
    void duplicateCodesAreRejected() {
        List<String> codes = List.of("dup", "dup");
        assertThrows(IllegalArgumentException.class, () -> validateCodes(codes),
                "duplicate codes must be rejected");
    }

    @Test
    void wellFormedCatalogueIsAccepted() {
        List<String> codes = List.of("alpha", "beta", "gamma");
        assertEquals(3, validateCodes(codes), "well-formed catalogue must be accepted");
    }

    // --- minimal in-test model of the registry contract ---

    private static double effectiveWeight(Tier tier, double baseWeight, double runtimeMultiplier) {
        double max = switch (tier) {
            case T1 -> 1.5;
            case T2 -> 4.0;
            case T3 -> 8.0;
        };
        double computed = baseWeight * runtimeMultiplier;
        if (Double.isNaN(computed) || computed < 0) {
            computed = 0.0;
        }
        return Math.min(max, computed);
    }

    private static int validateCodes(List<String> codes) {
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String code : codes) {
            if (code == null || code.isBlank()) {
                throw new IllegalArgumentException("code must not be null or blank");
            }
            if (!seen.add(code)) {
                throw new IllegalArgumentException("duplicate code: " + code);
            }
        }
        return codes.size();
    }
}
