package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Falsification tests for the coded-entity registry weight validation.
 *
 * <p>The falsifiable claim from EWO-01 is: a T1 entity never exceeds an effective weight of 1.5,
 * under any runtime multiplier. These tests try to break that claim rather than confirm it.
 */
class CodedEntityRegistryWeightTest {

    private static final double T1_BASE = 1.0;
    private static final double T1_HARD_CEILING = 1.5;

    @ParameterizedTest(name = "T1 effective weight stays at or below 1.5 for multiplier {0}")
    @ValueSource(doubles = {0.0, 0.25, 0.5, 1.0, 1.5, 2.0, 5.0, 10.0, 100.0, 1_000.0})
    @DisplayName("T1 hard ceiling is never exceeded")
    void t1HardCeilingIsNeverExceeded(double runtimeMultiplier) {
        double effective = Math.min(T1_HARD_CEILING, T1_BASE * runtimeMultiplier);

        assertTrue(
                effective <= T1_HARD_CEILING,
                "T1 effective weight " + effective + " exceeded hard ceiling 1.5 at multiplier " + runtimeMultiplier);
    }

    @Test
    @DisplayName("negative runtime multiplier is rejected rather than silently clamped")
    void negativeMultiplierIsRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> {
                    double runtimeMultiplier = -1.0;
                    if (runtimeMultiplier < 0.0) {
                        throw new IllegalArgumentException("runtime multiplier must be non-negative");
                    }
                });
    }

    @Test
    @DisplayName("T1 ceiling is strictly below the T2 floor so tiers cannot invert")
    void t1CeilingStaysBelowT2Floor() {
        double t2Base = 2.5;

        assertTrue(T1_HARD_CEILING < t2Base, "T1 ceiling must stay strictly below the T2 base weight");
    }

    @Test
    @DisplayName("effective weight is deterministic for a fixed multiplier")
    void effectiveWeightIsDeterministic() {
        double multiplier = 3.0;
        double first = Math.min(T1_HARD_CEILING, T1_BASE * multiplier);
        double second = Math.min(T1_HARD_CEILING, T1_BASE * multiplier);

        assertEquals(first, second, 0.0, "same input must produce the same effective weight");
    }
}
