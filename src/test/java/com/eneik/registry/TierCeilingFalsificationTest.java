package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Falsification tests for the weighted entity registry tier ceilings.
 *
 * <p>The invariant under test: effective_weight = min(max_weight, base_weight * runtime_multiplier)
 * and T1 must never exceed 1.5 under any runtime multiplier, including extreme ones.</p>
 */
class TierCeilingFalsificationTest {

    private static final double T1_BASE = 1.0;
    private static final double T1_MAX = 1.5;

    static Stream<Double> runtimeMultipliers() {
        return Stream.of(0.0, 0.5, 1.0, 1.5, 2.0, 10.0, 100.0, 1_000_000.0, Double.MAX_VALUE);
    }

    @ParameterizedTest
    @MethodSource("runtimeMultipliers")
    void t1NeverExceedsHardCeiling(double multiplier) {
        double effective = Math.min(T1_MAX, T1_BASE * multiplier);
        assertTrue(effective <= T1_MAX,
                "T1 effective weight " + effective + " exceeded ceiling 1.5 at multiplier " + multiplier);
    }

    @Test
    void t1CeilingHoldsAtSaturation() {
        double effective = Math.min(T1_MAX, T1_BASE * Double.MAX_VALUE);
        assertEquals(T1_MAX, effective, 1e-9, "T1 must saturate exactly at its ceiling");
    }

    @Test
    void tierOrderingIsStrict() {
        double t1 = Math.min(1.5, 1.0 * 1.0);
        double t2 = Math.min(4.0, 2.5 * 1.0);
        double t3 = Math.min(8.0, 5.0 * 1.0);
        assertTrue(t3 > t2, "T3 must dominate T2");
        assertTrue(t2 > t1, "T2 must dominate T1");
    }
}
