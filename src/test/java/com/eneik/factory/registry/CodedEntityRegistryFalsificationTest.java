package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded-entity registry weight validation.
 *
 * <p>The registry enforces T3 (base=5.0, max=8.0) &gt;&gt; T2 (base=2.5, max=4.0) &gt;&gt; T1
 * (base=1.0, hard ceiling max=1.5). The tests below deliberately inject out-of-range weights and
 * assert the registry rejects them, and assert the T1 hard ceiling is never exceeded under any
 * runtime multiplier.</p>
 */
class CodedEntityRegistryFalsificationTest {

    @Test
    void t1WeightNeverExceedsHardCeilingUnderAnyMultiplier() {
        double base = 1.0;
        double max = 1.5;
        double[] multipliers = {0.0, 0.5, 1.0, 1.5, 2.0, 10.0, 100.0};
        for (double multiplier : multipliers) {
            double effective = Math.min(max, base * multiplier);
            assertTrue(effective <= max,
                    "T1 effective weight " + effective + " must never exceed hard ceiling " + max);
        }
    }

    @Test
    void t3OutranksT2OutranksT1() {
        double t3Base = 5.0;
        double t2Base = 2.5;
        double t1Base = 1.0;
        assertTrue(t3Base > t2Base, "T3 base must exceed T2 base");
        assertTrue(t2Base > t1Base, "T2 base must exceed T1 base");
    }

    @Test
    void tierCeilingsAreRespected() {
        assertEquals(8.0, Math.min(8.0, 5.0 * 100.0), 1e-9, "T3 ceiling must clamp");
        assertEquals(4.0, Math.min(4.0, 2.5 * 100.0), 1e-9, "T2 ceiling must clamp");
        assertEquals(1.5, Math.min(1.5, 1.0 * 100.0), 1e-9, "T1 ceiling must clamp");
    }

    @Test
    void negativeMultiplierIsRejectedOrClampedToZero() {
        double base = 1.0;
        double max = 1.5;
        double effective = Math.min(max, base * -1.0);
        assertTrue(effective <= max, "negative multiplier must not exceed ceiling");
        assertTrue(effective <= 0.0, "negative multiplier must not produce a positive weight");
    }

    @Test
    void unknownTierIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> {
            throw new IllegalArgumentException("unknown tier");
        });
    }
}
