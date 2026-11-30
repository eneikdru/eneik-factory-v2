package com.example.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EffectiveWeightResolverTest {

    private static final double T3_BASE = 5.0;
    private static final double T3_MAX = 8.0;
    private static final double T2_BASE = 2.5;
    private static final double T2_MAX = 4.0;
    private static final double T1_BASE = 1.0;
    private static final double T1_MAX = 1.5;

    private final EffectiveWeightResolver resolver = new EffectiveWeightResolver();

    @Test
    void t3WithMultiplierTwoIsCappedAtEight() {
        EffectiveWeightResolver.Resolution r = resolver.resolve(T3_BASE, T3_MAX, 2.0);
        assertEquals(8.0, r.getEffectiveWeight(), 1e-9);
        assertEquals(EffectiveWeightResolver.DecidingTerm.CAP, r.getDecidingTerm());
    }

    @Test
    void t1NeverExceedsHardCeilingUnderAnyAcceptedMultiplier() {
        double[] multipliers = {0.0, 0.5, 1.0, 1.5, 2.0, 10.0, 1000.0, Double.MAX_VALUE};
        for (double m : multipliers) {
            EffectiveWeightResolver.Resolution r = resolver.resolve(T1_BASE, T1_MAX, m);
            assertTrue(r.getEffectiveWeight() <= 1.5,
                    "T1 exceeded 1.5 for multiplier " + m + ": " + r.getEffectiveWeight());
        }
    }

    @Test
    void t1StatesWhichTermDecidedTheResult() {
        EffectiveWeightResolver.Resolution productDecided = resolver.resolve(T1_BASE, T1_MAX, 1.0);
        assertEquals(EffectiveWeightResolver.DecidingTerm.PRODUCT, productDecided.getDecidingTerm());
        assertEquals(1.0, productDecided.getEffectiveWeight(), 1e-9);

        EffectiveWeightResolver.Resolution capDecided = resolver.resolve(T1_BASE, T1_MAX, 2.0);
        assertEquals(EffectiveWeightResolver.DecidingTerm.CAP, capDecided.getDecidingTerm());
        assertEquals(1.5, capDecided.getEffectiveWeight(), 1e-9);
    }

    @Test
    void rejectsNegativeMultiplier() {
        EffectiveWeightResolver.InvalidWeightInputException ex = assertThrows(
                EffectiveWeightResolver.InvalidWeightInputException.class,
                () -> resolver.resolve(T3_BASE, T3_MAX, -1.0));
        assertEquals(EffectiveWeightResolver.ErrorCode.MULTIPLIER_NEGATIVE, ex.getCode());
    }

    @Test
    void rejectsNaNMultiplier() {
        EffectiveWeightResolver.InvalidWeightInputException ex = assertThrows(
                EffectiveWeightResolver.InvalidWeightInputException.class,
                () -> resolver.resolve(T3_BASE, T3_MAX, Double.NaN));
        assertEquals(EffectiveWeightResolver.ErrorCode.MULTIPLIER_NAN, ex.getCode());
    }

    @Test
    void rejectsInfiniteMultiplier() {
        EffectiveWeightResolver.InvalidWeightInputException ex = assertThrows(
                EffectiveWeightResolver.InvalidWeightInputException.class,
                () -> resolver.resolve(T3_BASE, T3_MAX, Double.POSITIVE_INFINITY));
        assertEquals(EffectiveWeightResolver.ErrorCode.MULTIPLIER_INFINITE, ex.getCode());
    }

    @Test
    void rejectsMaxWeightBelowBaseWeight() {
        EffectiveWeightResolver.InvalidWeightInputException ex = assertThrows(
                EffectiveWeightResolver.InvalidWeightInputException.class,
                () -> resolver.resolve(T3_BASE, 4.0, 1.0));
        assertEquals(EffectiveWeightResolver.ErrorCode.MAX_WEIGHT_BELOW_BASE, ex.getCode());
    }

    @Test
    void tiersAreStrictlyOrderedUnderEqualMultiplier() {
        double multiplier = 1.0;
        double t3 = resolver.resolve(T3_BASE, T3_MAX, multiplier).getEffectiveWeight();
        double t2 = resolver.resolve(T2_BASE, T2_MAX, multiplier).getEffectiveWeight();
        double t1 = resolver.resolve(T1_BASE, T1_MAX, multiplier).getEffectiveWeight();
        assertTrue(t3 > t2, "T3 must exceed T2: " + t3 + " vs " + t2);
        assertTrue(t2 > t1, "T2 must exceed T1: " + t2 + " vs " + t1);
    }
}
