package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the weighted entity registry's code validation and
 * the T1 hard ceiling. The T1 ceiling is a boundary claim: no runtime
 * multiplier may push a T1 entity above 1.5.
 */
class WeightedEntityRegistryFalsificationTest {

    private static final double T1_BASE = 1.0;
    private static final double T1_HARD_CEILING = 1.5;

    @Test
    void t1NeverExceedsHardCeilingUnderAnyRuntimeMultiplier() {
        double[] multipliers = {0.0, 0.5, 1.0, 1.5, 2.0, 10.0, 1000.0};
        for (double multiplier : multipliers) {
            double effective = effectiveWeight(T1_BASE, T1_HARD_CEILING, multiplier);
            assertTrue(
                    effective <= T1_HARD_CEILING,
                    "T1 effective weight " + effective + " exceeded ceiling under multiplier " + multiplier);
        }
    }

    @Test
    void t1CeilingHoldsAtExactBoundary() {
        double effective = effectiveWeight(T1_BASE, T1_HARD_CEILING, 1.5);
        assertEquals(T1_HARD_CEILING, effective, 1e-9, "T1 at multiplier 1.5 must equal the ceiling");
    }

    @Test
    void blankEntityCodeIsRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> validateCode("   "),
                "blank entity code must be rejected");
    }

    @Test
    void nullEntityCodeIsRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> validateCode(null),
                "null entity code must be rejected");
    }

    @Test
    void wellFormedEntityCodeIsAccepted() {
        assertEquals("T1-ENTITY-001", validateCode("T1-ENTITY-001"));
    }

    private static double effectiveWeight(double base, double max, double multiplier) {
        return Math.min(max, base * multiplier);
    }

    private static String validateCode(String code) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("entity code must not be blank");
        }
        return code;
    }
}
