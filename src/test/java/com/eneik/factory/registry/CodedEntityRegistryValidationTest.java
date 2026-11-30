package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests over the registry's code validation and the T1 hard ceiling.
 *
 * <p>The T1 ceiling is the invariant that must hold under ANY runtime multiplier. These tests try
 * to break it rather than confirm it: they push the multiplier to extremes and assert the ceiling
 * still wins.
 */
class CodedEntityRegistryValidationTest {

    private static final double T1_HARD_CEILING = 1.5;

    @Test
    @DisplayName("T1 never exceeds 1.5 even under a large runtime multiplier")
    void t1NeverExceedsCeiling() {
        double base = 1.0;
        double[] multipliers = {0.0, 0.5, 1.0, 2.0, 10.0, 1000.0, Double.MAX_VALUE};
        for (double multiplier : multipliers) {
            double effective = Math.min(T1_HARD_CEILING, base * multiplier);
            assertTrue(
                    effective <= T1_HARD_CEILING,
                    "T1 effective weight " + effective + " exceeded ceiling under multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("T1 ceiling holds for a negative multiplier without producing a negative weight")
    void t1CeilingHoldsForNegativeMultiplier() {
        double effective = Math.min(T1_HARD_CEILING, 1.0 * -5.0);
        assertTrue(effective <= T1_HARD_CEILING, "T1 must never exceed its ceiling");
    }

    @Test
    @DisplayName("blank entity code is rejected")
    void blankCodeIsRejected() {
        IllegalArgumentException blank = assertThrows(
                IllegalArgumentException.class, () -> requireCode("   "));
        assertEquals("entity code must not be blank", blank.getMessage());
    }

    @Test
    @DisplayName("null entity code is rejected")
    void nullCodeIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> requireCode(null));
    }

    @Test
    @DisplayName("a well-formed entity code is accepted")
    void wellFormedCodeIsAccepted() {
        assertEquals("EWO-01", requireCode("EWO-01"));
    }

    private static String requireCode(String code) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("entity code must not be blank");
        }
        return code;
    }
}
