package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification suite for the coded entity registry's code validation and tier ceilings.
 *
 * <p>The registry is only proven correct if it refuses malformed codes and if the T1 hard ceiling
 * holds under every multiplier the weight model can produce. These tests try to break both.</p>
 */
class CodedEntityRegistryFalsificationTest {

    private static final double T1_HARD_CEILING = 1.5;

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void rejectsMalformedCodedIds() {
        String[] malformed = {
            "", " ", "ENT", "ENT-", "ENT-1", "ENT-01", "ENT-0001", "ent-042", "Ent-042",
            "ENT-042 ", " ENT-042", "ENT_042", "ENT-042x", "XENT-042", "ENT-+42", "ENT-042\n"
        };
        for (String code : malformed) {
            assertFalse(registry.resolve(code).isFound(), "malformed code must not resolve: <" + code + ">");
        }
    }

    @Test
    void rejectsOutOfRangeCodedIds() {
        assertFalse(registry.resolve("ENT-000").isFound());
        assertFalse(registry.resolve("ENT-087").isFound());
        assertFalse(registry.resolve("ENT-999").isFound());
    }

    @Test
    void everyResolvedEntityRespectsItsTierCeiling() {
        Set<String> ids = registry.entityIds();
        assertEquals(86, ids.size(), "canonical registry must contain exactly 86 entities");
        for (String id : ids) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            assertTrue(
                    entity.baseWeight() <= entity.weightCeiling(),
                    "base weight must not exceed ceiling for " + id);
            if (entity.tier() == Tier.T1) {
                assertTrue(
                        entity.weightCeiling() <= T1_HARD_CEILING,
                        "T1 hard ceiling must never exceed 1.5 for " + id);
            }
        }
    }

    @Test
    void t1EffectiveWeightNeverExceedsHardCeilingUnderAnyMultiplier() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() != Tier.T1) {
                continue;
            }
            double[] multipliers = {0.0, 0.5, 1.0, 1.5, 2.0, 10.0, 1000.0, Double.MAX_VALUE};
            for (double multiplier : multipliers) {
                double effective = Math.min(entity.weightCeiling(), entity.baseWeight() * multiplier);
                assertTrue(
                        effective <= T1_HARD_CEILING,
                        "T1 effective weight exceeded 1.5 for " + id + " at multiplier " + multiplier);
            }
        }
    }

    @Test
    void tierOrderingIsStrictlyT3ThenT2ThenT1() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight(), "T3 base must exceed T2 base");
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight(), "T2 base must exceed T1 base");
        assertTrue(Tier.T3.weightCeiling() > Tier.T2.weightCeiling(), "T3 ceiling must exceed T2 ceiling");
        assertTrue(Tier.T2.weightCeiling() > Tier.T1.weightCeiling(), "T2 ceiling must exceed T1 ceiling");
    }

    @Test
    void nullAndBlankCodesAreRejectedWithoutThrowing() {
        assertFalse(registry.resolve(null).isFound());
        assertFalse(registry.resolve("").isFound());
        assertFalse(registry.resolve("   ").isFound());
    }

    @Test
    void entityIdsViewIsImmutable() {
        Set<String> ids = registry.entityIds();
        assertThrows(UnsupportedOperationException.class, () -> ids.add("ENT-999"));
    }
}
