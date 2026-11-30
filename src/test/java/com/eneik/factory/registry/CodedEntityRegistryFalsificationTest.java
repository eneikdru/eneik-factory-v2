package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry: they try to break the
 * registry's code validation rather than merely confirming the happy path.
 */
class CodedEntityRegistryFalsificationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void rejectsMalformedCodedIdsWithoutThrowing() {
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
            "ENT-04X",
            "ENT-+42",
            "ENT--42",
            "ENT-999",
            "ENT-000",
            "ENT-087",
            "SLOT-02",
            "not-a-coded-id"
        };
        for (String candidate : malformed) {
            EntityResolution resolution = registry.resolve(candidate);
            assertFalse(resolution.isFound(), "expected not-found for: <" + candidate + ">");
            assertTrue(resolution.entity().isEmpty(), "expected empty entity for: <" + candidate + ">");
        }
    }

    @Test
    void rejectsNullCodedId() {
        EntityResolution resolution = registry.resolve(null);
        assertFalse(resolution.isFound());
        assertTrue(resolution.entity().isEmpty());
    }

    @Test
    void everyEnumeratedIdResolvesBackToItself() {
        Set<String> ids = registry.entityIds();
        assertEquals(86, ids.size());
        for (String id : ids) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "enumerated id must resolve: " + id);
            CodedEntity entity = resolution.entity().orElseThrow();
            assertEquals(id, entity.entityId());
        }
    }

    @Test
    void tierCeilingsAreNeverExceededByBaseWeights() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            assertTrue(
                entity.baseWeight() <= entity.weightCeiling(),
                "base weight must not exceed ceiling for " + id);
            assertTrue(entity.baseWeight() > 0.0, "base weight must be positive for " + id);
        }
    }

    @Test
    void t1EntitiesNeverExceedHardCeilingOfOnePointFive() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(
                    entity.weightCeiling() <= 1.5,
                    "T1 ceiling must never exceed 1.5 for " + id);
                assertTrue(
                    entity.baseWeight() <= 1.5,
                    "T1 base weight must never exceed 1.5 for " + id);
            }
        }
    }

    @Test
    void tierOrderingIsStrictlyT3OverT2OverT1() {
        double t3Min = Double.MAX_VALUE;
        double t2Max = 0.0;
        double t2Min = Double.MAX_VALUE;
        double t1Max = 0.0;
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            switch (entity.tier()) {
                case T3 -> t3Min = Math.min(t3Min, entity.baseWeight());
                case T2 -> {
                    t2Max = Math.max(t2Max, entity.baseWeight());
                    t2Min = Math.min(t2Min, entity.baseWeight());
                }
                case T1 -> t1Max = Math.max(t1Max, entity.baseWeight());
                default -> throw new AssertionError("unexpected tier: " + entity.tier());
            }
        }
        assertTrue(t3Min > t2Max, "T3 base weights must dominate T2");
        assertTrue(t2Min > t1Max, "T2 base weights must dominate T1");
    }

    @Test
    void entityIdsViewIsImmutable() {
        Set<String> ids = registry.entityIds();
        assertThrows(UnsupportedOperationException.class, () -> ids.add("ENT-999"));
    }
}
