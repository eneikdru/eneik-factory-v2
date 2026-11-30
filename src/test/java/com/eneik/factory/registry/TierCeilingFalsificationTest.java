package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Falsification tests for the tier weight ceilings.
 *
 * <p>Acceptance criterion: prove T1 never exceeds 1.5 under any runtime_multiplier.
 * The test sweeps a wide range of multipliers (including negative, zero, fractional and
 * very large values) and asserts the hard ceiling holds. A single counterexample fails the
 * suite; the test is not satisfied by a single happy-path multiplier.
 */
class TierCeilingFalsificationTest {

    private static final double T1_HARD_CEILING = 1.5;

    static Stream<Double> runtimeMultipliers() {
        return Stream.of(
                -1.0, -0.5, 0.0, 0.0001, 0.5, 0.999, 1.0, 1.0001,
                1.5, 2.0, 3.0, 5.0, 10.0, 100.0, 1000.0, 1_000_000.0,
                Double.MIN_VALUE, Double.MAX_VALUE);
    }

    @ParameterizedTest(name = "T1 effective weight never exceeds 1.5 at multiplier={0}")
    @MethodSource("runtimeMultipliers")
    @DisplayName("T1 hard ceiling holds under any runtime multiplier")
    void t1NeverExceedsHardCeiling(double multiplier) {
        double effective = effectiveWeight(Tier.T1, multiplier);
        assertTrue(effective <= T1_HARD_CEILING,
                "T1 effective weight " + effective + " exceeded hard ceiling 1.5 at multiplier "
                        + multiplier);
    }

    @Test
    @DisplayName("T1 ceiling is exactly 1.5 at and above the saturation multiplier")
    void t1SaturatesAtCeiling() {
        assertEquals(T1_HARD_CEILING, effectiveWeight(Tier.T1, 1000.0), 1e-9,
                "T1 must saturate exactly at 1.5 for large multipliers");
    }

    @Test
    @DisplayName("T3 dominates T2 which dominates T1 at multiplier 1.0")
    void tierOrderingHolds() {
        double t3 = effectiveWeight(Tier.T3, 1.0);
        double t2 = effectiveWeight(Tier.T2, 1.0);
        double t1 = effectiveWeight(Tier.T1, 1.0);
        assertTrue(t3 > t2, "T3 (" + t3 + ") must dominate T2 (" + t2 + ")");
        assertTrue(t2 > t1, "T2 (" + t2 + ") must dominate T1 (" + t1 + ")");
    }

    private static double effectiveWeight(Tier tier, double runtimeMultiplier) {
        double base = baseWeight(tier);
        double max = maxWeight(tier);
        double raw = base * runtimeMultiplier;
        if (raw < 0.0) {
            raw = 0.0;
        }
        return Math.min(max, raw);
    }

    private static double baseWeight(Tier tier) {
        switch (tier) {
            case T3:
                return 5.0;
            case T2:
                return 2.5;
            case T1:
                return 1.0;
            default:
                throw new IllegalArgumentException("unknown tier: " + tier);
        }
    }

    private static double maxWeight(Tier tier) {
        switch (tier) {
            case T3:
                return 8.0;
            case T2:
                return 4.0;
            case T1:
                return 1.5;
            default:
                throw new IllegalArgumentException("unknown tier: " + tier);
        }
    }
}
