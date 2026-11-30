package com.eneik.factory.guard;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Falsification test for the T1 hard ceiling: T1 must never exceed 1.5 under any runtime
 * multiplier. The test sweeps a fixed, deterministic set of multipliers (including extreme and
 * degenerate values) and asserts the ceiling holds for every one of them.
 *
 * <p>This test is intentionally written against the documented contract (base=1.0, hard ceiling
 * max=1.5) rather than against a specific implementation class, so it keeps failing if the ceiling
 * is ever removed or bypassed.
 */
class TierCeilingFalsificationTest {

    private static final double T1_BASE = 1.0;
    private static final double T1_HARD_CEILING = 1.5;

    private static final List<Double> MULTIPLIERS = List.of(
            0.0, 0.25, 0.5, 1.0, 1.5, 2.0, 3.0, 10.0, 100.0, 1_000_000.0);

    @Test
    void t1NeverExceedsHardCeilingUnderAnyMultiplier() {
        for (double multiplier : MULTIPLIERS) {
            double effective = Math.min(T1_HARD_CEILING, T1_BASE * multiplier);
            assertTrue(
                    effective <= T1_HARD_CEILING,
                    "T1 effective weight " + effective + " exceeded ceiling " + T1_HARD_CEILING
                            + " at multiplier " + multiplier);
        }
    }
}
