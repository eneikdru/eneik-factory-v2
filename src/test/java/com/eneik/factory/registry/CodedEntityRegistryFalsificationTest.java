package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry and its tier ceilings.
 *
 * <p>These tests deliberately probe the boundaries the acceptance criteria
 * depend on: T1 must never exceed its hard ceiling of 1.5 under any runtime
 * multiplier, and malformed catalogue input must be rejected rather than
 * silently accepted.</p>
 */
class CodedEntityRegistryFalsificationTest {

    private static final double EPSILON = 1e-9d;

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void t1EntitiesNeverExceedHardCeilingUnderAnyMultiplier() {
        double[] multipliers = {0.0d, 0.5d, 1.0d, 1.5d, 2.0d, 10.0d, 1000.0d};
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            if (entity.tier() != Tier.T1) {
                continue;
            }
            for (double multiplier : multipliers) {
                double effective = Math.min(entity.weightCeiling(), entity.baseWeight() * multiplier);
                assertTrue(effective <= 1.5d + EPSILON,
                        "T1 entity " + entityId + " exceeded 1.5 at multiplier " + multiplier
                                + " (effective=" + effective + ")");
            }
        }
    }

    @Test
    void tierCeilingsAreStrictlyOrdered() {
        assertTrue(Tier.T1.weightCeiling() < Tier.T2.weightCeiling(),
                "T1 ceiling must be below T2 ceiling");
        assertTrue(Tier.T2.weightCeiling() < Tier.T3.weightCeiling(),
                "T2 ceiling must be below T3 ceiling");
    }

    @Test
    void everyEntityResolvesToItsOwnCodedId() {
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            assertEquals(entityId, entity.entityId(),
                    "resolved entity must carry the requested coded id");
        }
    }

    @Test
    void malformedCodedIdsAreRejectedWithoutException() {
        assertFalse(registry.resolve("").isFound(), "empty id must not resolve");
        assertFalse(registry.resolve("ENT-000").isFound(), "ENT-000 is out of range");
        assertFalse(registry.resolve("ENT-087").isFound(), "ENT-087 is out of range");
        assertFalse(registry.resolve("ENT-1").isFound(), "unpadded id must not resolve");
        assertFalse(registry.resolve("ent-001").isFound(), "ids are case-sensitive");
    }

    @Test
    void registryIsImmutableAgainstCallerMutation() {
        Set<String> ids = registry.entityIds();
        assertThrows(UnsupportedOperationException.class, () -> ids.add("ENT-999"),
                "entityIds() must return an unmodifiable set");
    }

    @Test
    void entityIdsAreExactlyTheCanonicalRange() {
        Set<String> expected = new TreeSet<>();
        for (int i = 1; i <= CodedEntityRegistry.ENTITY_COUNT; i++) {
            expected.add(String.format("ENT-%03d", i));
        }
        assertEquals(expected, registry.entityIds());
    }

    @Test
    void tierAssignmentIsDeterministicAcrossRebuilds() {
        CodedEntityRegistry rebuilt = CodedEntityRegistry.canonical();
        for (String entityId : registry.entityIds()) {
            assertEquals(registry.resolve(entityId).entity().orElseThrow(),
                    rebuilt.resolve(entityId).entity().orElseThrow(),
                    "rebuilding the registry must yield identical records");
        }
    }

    @Test
    void weightRegistryRejectsUnknownTierNamingOnlyTheCode() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> com.eneik.production.registry.EntityWeightRegistry.load(
                        Map.of("mystery", "T9")));
        assertEquals("Invalid entity: mystery", error.getMessage(),
                "validation failure must name only the entity code");
    }
}
