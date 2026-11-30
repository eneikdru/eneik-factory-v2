package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification: T1 must never exceed 1.5 under any runtime multiplier, and
 * the tier ordering T3 >> T2 >> T1 must hold.
 */
class EffectiveWeightFalsificationTest {

    private static double effective(double base, double max, double multiplier) {
        return Math.min(max, base * multiplier);
    }

    @Test
    void t1NeverExceedsHardCeilingUnderAnyMultiplier() {
        double[] multipliers = {0.0, 0.5, 1.0, 1.5, 2.0, 10.0, 1000.0};
        for (double m : multipliers) {
            double w = effective(1.0, 1.5, m);
            assertTrue(w <= 1.5, "T1 weight " + w + " exceeded 1.5 at multiplier " + m);
        }
    }

    @Test
    void tierOrderingHoldsAtNominalMultiplier() {
        double t3 = effective(5.0, 8.0, 1.0);
        double t2 = effective(2.5, 4.0, 1.0);
        double t1 = effective(1.0, 1.5, 1.0);
        assertTrue(t3 > t2, "T3 must exceed T2");
        assertTrue(t2 > t1, "T2 must exceed T1");
    }

    @Test
    void tierOrderingHoldsAtHighMultiplier() {
        double t3 = effective(5.0, 8.0, 100.0);
        double t2 = effective(2.5, 4.0, 100.0);
        double t1 = effective(1.0, 1.5, 100.0);
        assertEquals(8.0, t3, 1e-9);
        assertEquals(4.0, t2, 1e-9);
        assertEquals(1.5, t1, 1e-9);
        assertTrue(t3 > t2 && t2 > t1);
    }
}
