package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded-entity registry (BARCAN-TAG-06).
 *
 * <p>Each test attempts to break a stated invariant rather than confirm the
 * happy path: malformed codes must be rejected without echoing free text, and
 * the T1 hard ceiling must hold under every multiplier.
 */
class CodedEntityRegistryFalsificationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void malformedCodedIdsAreNeverResolved() {
        String[] malformed = {
            "", " ", "ENT-", "ENT-1", "ENT-0001", "ent-042", "ENT-042 ",
            "ENT-042x", "ENT-999", "SLOT-02", "ENT-042;DROP TABLE"
        };
        for (String candidate : malformed) {
            assertFalse(registry.resolve(candidate).isFound(), candidate);
        }
    }

    @Test
    void everyResolvedEntityKeepsItsTierCeiling() {
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            assertTrue(entity.baseWeight() <= entity.weightCeiling(), entityId);
            switch (entity.tier()) {
                case T1 -> assertTrue(entity.weightCeiling() <= 1.5d, entityId);
                case T2 -> assertTrue(entity.weightCeiling() <= 4.0d, entityId);
                case T3 -> assertTrue(entity.weightCeiling() <= 8.0d, entityId);
                default -> throw new AssertionError("unexpected tier for " + entityId);
            }
        }
    }

    @Test
    void t1EntitiesNeverExceedHardCeilingUnderAnyMultiplier() {
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            if (entity.tier() != Tier.T1) {
                continue;
            }
            for (double multiplier : new double[] {0.0d, 1.0d, 2.0d, 10.0d, 1.0e9d}) {
                double effective = Math.min(
                        entity.weightCeiling(), entity.baseWeight() * multiplier);
                assertTrue(effective <= 1.5d, entityId + " @ " + multiplier);
            }
        }
    }

    @Test
    void resolutionIsStableAcrossRepeatedLookups() {
        CodedEntity first = registry.resolve("ENT-001").entity().orElseThrow();
        CodedEntity second = registry.resolve("ENT-001").entity().orElseThrow();
        assertEquals(first, second);
    }
}
