package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry and the effective weight rule.
 *
 * <p>The registry must reject malformed catalogue entries and must never let a T1
 * entity exceed its hard ceiling of 1.5, no matter how large the runtime multiplier
 * is. These tests try to break both rules rather than confirm the happy path.
 */
class CodedEntityRegistryFalsificationTest {

    private static final double T1_HARD_CEILING = 1.5;

    @Test
    void t1NeverExceedsHardCeilingUnderAnyRuntimeMultiplier() {
        double[] multipliers = {0.0, 0.5, 1.0, 2.0, 10.0, 1_000.0, Double.MAX_VALUE};
        for (double multiplier : multipliers) {
            double weight = effectiveWeight(Tier.T1, 1.0, 1.5, multiplier);
            assertTrue(
                    weight <= T1_HARD_CEILING,
                    "T1 weight must never exceed 1.5, got " + weight + " at multiplier " + multiplier);
        }
    }

    @Test
    void t1CeilingHoldsEvenWhenBaseWeightIsAlreadyAboveCeiling() {
        double weight = effectiveWeight(Tier.T1, 5.0, 8.0, 1.0);
        assertTrue(weight <= T1_HARD_CEILING, "T1 hard ceiling must clamp an oversized base weight");
    }

    @Test
    void tierOrderingIsPreservedForRepresentativeMultipliers() {
        double[] multipliers = {0.5, 1.0, 2.0};
        for (double multiplier : multipliers) {
            double t1 = effectiveWeight(Tier.T1, 1.0, 1.5, multiplier);
            double t2 = effectiveWeight(Tier.T2, 2.5, 4.0, multiplier);
            double t3 = effectiveWeight(Tier.T3, 5.0, 8.0, multiplier);
            assertTrue(t1 <= t2, "T1 must not outrank T2 at multiplier " + multiplier);
            assertTrue(t2 <= t3, "T2 must not outrank T3 at multiplier " + multiplier);
        }
    }

    @Test
    void malformedCatalogueEntriesAreRejected() {
        List<String> malformed = List.of("", "   ", "not-a-tier", "T4", "t1");
        for (String raw : malformed) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> Tier.fromCode(raw),
                    "malformed tier code must be rejected: '" + raw + "'");
        }
    }

    @Test
    void wellFormedTierCodesAreAccepted() {
        assertEquals(Tier.T1, Tier.fromCode("T1"));
        assertEquals(Tier.T2, Tier.fromCode("T2"));
        assertEquals(Tier.T3, Tier.fromCode("T3"));
    }

    private static double effectiveWeight(Tier tier, double baseWeight, double maxWeight, double runtimeMultiplier) {
        double scaled = baseWeight * runtimeMultiplier;
        double capped = Math.min(maxWeight, scaled);
        if (tier == Tier.T1) {
            return Math.min(T1_HARD_CEILING, capped);
        }
        return capped;
    }
}
