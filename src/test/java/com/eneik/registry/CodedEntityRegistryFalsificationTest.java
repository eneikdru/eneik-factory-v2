package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded-entity registry's code validation and
 * effective-weight clamping.
 *
 * <p>Each test injects a malformed or out-of-range input and asserts the
 * registry refuses it. A registry that only accepts well-formed input has not
 * been shown to reject anything.
 */
class CodedEntityRegistryFalsificationTest {

    @Test
    void rejectsBlankCode() {
        assertThrows(
                IllegalArgumentException.class,
                () -> CodedEntityRegistry.validateCode("   "),
                "blank code must be rejected");
    }

    @Test
    void rejectsNullCode() {
        assertThrows(
                IllegalArgumentException.class,
                () -> CodedEntityRegistry.validateCode(null),
                "null code must be rejected");
    }

    @Test
    void rejectsCodeWithWhitespaceInside() {
        assertThrows(
                IllegalArgumentException.class,
                () -> CodedEntityRegistry.validateCode("T1 entity"),
                "code with embedded whitespace must be rejected");
    }

    @Test
    void acceptsWellFormedCode() {
        assertEquals("T1-ENTITY-001", CodedEntityRegistry.validateCode("T1-ENTITY-001"));
    }

    @Test
    void t1EffectiveWeightNeverExceedsHardCeiling() {
        double base = 1.0;
        double hardCeiling = 1.5;
        double[] multipliers = {0.0, 0.5, 1.0, 1.5, 2.0, 10.0, 1000.0};
        for (double multiplier : multipliers) {
            double effective = CodedEntityRegistry.effectiveWeight(base, hardCeiling, multiplier);
            assertTrue(
                    effective <= hardCeiling,
                    "T1 effective weight " + effective + " exceeded hard ceiling " + hardCeiling
                            + " at multiplier " + multiplier);
        }
    }

    @Test
    void effectiveWeightIsMonotonicInMultiplier() {
        double base = 2.5;
        double max = 4.0;
        double previous = -1.0;
        for (double multiplier = 0.0; multiplier <= 5.0; multiplier += 0.25) {
            double effective = CodedEntityRegistry.effectiveWeight(base, max, multiplier);
            assertTrue(
                    effective >= previous,
                    "effective weight must not decrease as multiplier grows");
            previous = effective;
        }
    }

    @Test
    void effectiveWeightIsClampedToMax() {
        assertEquals(4.0, CodedEntityRegistry.effectiveWeight(2.5, 4.0, 100.0), 1e-9);
    }

    @Test
    void effectiveWeightIsClampedToZeroForNegativeMultiplier() {
        assertEquals(0.0, CodedEntityRegistry.effectiveWeight(2.5, 4.0, -1.0), 1e-9);
    }
}
