package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry.
 *
 * <p>These tests deliberately feed malformed and out-of-range coded ids to the
 * registry to prove it refuses them rather than silently resolving a wrong
 * entity. A registry that only passes on well-formed input is not verified.
 */
class CodedEntityRegistryFalsificationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void malformedCodedIdsAreNeverResolved() {
        String[] malformed = {
            "",
            " ",
            "ENT",
            "ENT-",
            "ENT-1",
            "ENT-01",
            "ENT-0001",
            "ent-042",
            "ENT-042 ",
            " ENT-042",
            "ENT_042",
            "ENT-042x",
            "ENT-+42",
            "ENT--42",
            "ENT-999",
            "ENT-000",
            "ENT-087",
            "ENT-1000",
            "SLOT-02",
            "TASK",
        };
        for (String candidate : malformed) {
            assertFalse(
                    registry.resolve(candidate).isFound(),
                    "registry must not resolve malformed coded id: " + candidate);
        }
    }

    @Test
    void nullCodedIdIsRejectedWithoutException() {
        assertFalse(registry.resolve(null).isFound());
    }

    @Test
    void everyResolvedEntityRespectsItsTierCeiling() {
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            assertTrue(
                    entity.baseWeight() <= entity.weightCeiling(),
                    "base weight must not exceed ceiling for " + entityId);
            assertTrue(
                    entity.baseWeight() >= 0.0d,
                    "base weight must be non-negative for " + entityId);
        }
    }

    @Test
    void t1EntitiesNeverExceedHardCeilingOfOnePointFive() {
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(
                        entity.weightCeiling() <= 1.5d,
                        "T1 ceiling must never exceed 1.5 for " + entityId);
                assertTrue(
                        entity.baseWeight() <= 1.5d,
                        "T1 base weight must never exceed 1.5 for " + entityId);
            }
        }
    }

    @Test
    void tierOrderingIsStrictlyT3OverT2OverT1() {
        double t3Ceiling = ceilingFor(Tier.T3);
        double t2Ceiling = ceilingFor(Tier.T2);
        double t1Ceiling = ceilingFor(Tier.T1);
        assertTrue(t3Ceiling > t2Ceiling, "T3 ceiling must exceed T2 ceiling");
        assertTrue(t2Ceiling > t1Ceiling, "T2 ceiling must exceed T1 ceiling");
    }

    @Test
    void entityIdsAreUniqueAndNonEmpty() {
        assertEquals(registry.entityIds().size(), registry.entityIds().stream().distinct().count());
        assertFalse(registry.entityIds().isEmpty());
    }

    @Test
    void resolutionIsStableAcrossRepeatedCalls() {
        EntityResolution first = registry.resolve("ENT-001");
        EntityResolution second = registry.resolve("ENT-001");
        assertEquals(first.entity(), second.entity());
    }

    @Test
    void canonicalRegistryIsImmutableAgainstCallerMutation() {
        assertThrows(
                UnsupportedOperationException.class,
                () -> registry.entityIds().add("ENT-999"));
    }

    private double ceilingFor(Tier tier) {
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            if (entity.tier() == tier) {
                return entity.weightCeiling();
            }
        }
        throw new AssertionError("no entity found for tier " + tier);
    }
}
