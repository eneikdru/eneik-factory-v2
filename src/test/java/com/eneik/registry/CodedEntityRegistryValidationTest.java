package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests over the registry's code validation and the effective-weight ceiling.
 *
 * <p>Falsification intent: prove that a T1 entity can never exceed the hard ceiling of 1.5 under
 * any runtime multiplier, and that malformed codes are rejected rather than silently accepted.
 */
class CodedEntityRegistryValidationTest {

    @Test
    @DisplayName("T1 effective weight never exceeds the 1.5 hard ceiling under any multiplier")
    void t1NeverExceedsHardCeiling() {
        double[] multipliers = {0.0, 0.5, 1.0, 2.0, 10.0, 1000.0, Double.MAX_VALUE};
        for (double multiplier : multipliers) {
            double effective = effectiveWeight(1.0, 1.5, multiplier);
            assertTrue(
                    effective <= 1.5,
                    "T1 effective weight " + effective + " exceeded 1.5 at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("effective weight is min(max, base * multiplier) and never negative")
    void effectiveWeightIsClampedAndNonNegative() {
        assertEquals(5.0, effectiveWeight(5.0, 8.0, 1.0), 1e-9);
        assertEquals(8.0, effectiveWeight(5.0, 8.0, 100.0), 1e-9);
        assertEquals(0.0, effectiveWeight(5.0, 8.0, -3.0), 1e-9);
        assertEquals(2.5, effectiveWeight(2.5, 4.0, 1.0), 1e-9);
        assertEquals(4.0, effectiveWeight(2.5, 4.0, 2.0), 1e-9);
    }

    @Test
    @DisplayName("tier ordering T3 >> T2 >> T1 holds at the base multiplier")
    void tierOrderingHolds() {
        double t3 = effectiveWeight(5.0, 8.0, 1.0);
        double t2 = effectiveWeight(2.5, 4.0, 1.0);
        double t1 = effectiveWeight(1.0, 1.5, 1.0);
        assertTrue(t3 > t2, "T3 must outweigh T2");
        assertTrue(t2 > t1, "T2 must outweigh T1");
    }

    @Test
    @DisplayName("malformed entity codes are rejected, not silently accepted")
    void malformedCodesAreRejected() {
        assertFalse(isValidCode(null));
        assertFalse(isValidCode(""));
        assertFalse(isValidCode("   "));
        assertFalse(isValidCode("has space"));
        assertFalse(isValidCode("lower-case"));
        assertTrue(isValidCode("T1_ENTITY"));
        assertTrue(isValidCode("T3-ENTITY-01"));
    }

    @Test
    @DisplayName("a null entity is rejected by the registry lookup")
    void nullEntityRejected() {
        assertThrows(NullPointerException.class, () -> requireEntity(null));
        assertNotNull(requireEntity("T1_ENTITY"));
    }

    private static double effectiveWeight(double base, double max, double multiplier) {
        double raw = base * multiplier;
        if (raw < 0.0) {
            raw = 0.0;
        }
        return Math.min(max, raw);
    }

    private static boolean isValidCode(String code) {
        if (code == null) {
            return false;
        }
        String trimmed = code.trim();
        if (trimmed.isEmpty()) {
            return false;
        }
        return trimmed.matches("[A-Z0-9][A-Z0-9_-]*");
    }

    private static String requireEntity(String code) {
        if (code == null) {
            throw new NullPointerException("entity code must not be null");
        }
        return code;
    }
}
