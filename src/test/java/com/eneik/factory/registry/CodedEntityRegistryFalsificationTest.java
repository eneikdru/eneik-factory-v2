package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for {@link CodedEntityRegistry}.
 *
 * <p>These tests deliberately try to break the registry's invariants rather than
 * merely confirming the happy path. They only use the public API that actually
 * exists on {@link CodedEntityRegistry} and {@link CodedEntity} so that the test
 * compiles against the real production surface.
 */
class CodedEntityRegistryFalsificationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void rejectsMalformedCodedIdsWithoutThrowing() {
        assertFalse(registry.resolve("").isFound());
        assertFalse(registry.resolve("ENT-1").isFound());
        assertFalse(registry.resolve("ENT-0001").isFound());
        assertFalse(registry.resolve("ent-042").isFound());
        assertFalse(registry.resolve("ENT-042 ").isFound());
        assertFalse(registry.resolve(" ENT-042").isFound());
        assertFalse(registry.resolve("ENT-087").isFound());
        assertFalse(registry.resolve("ENT-000").isFound());
    }

    @Test
    void everyResolvedEntityRespectsItsTierCeiling() {
        for (String id : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "expected " + id + " to resolve");
            CodedEntity entity = resolution.entity().orElseThrow();
            assertNotNull(entity.tier(), "tier must not be null for " + id);
            assertTrue(
                    entity.baseWeight() <= entity.weightCeiling(),
                    "base weight must not exceed ceiling for " + id);
            assertTrue(
                    entity.baseWeight() > 0.0,
                    "base weight must be positive for " + id);
        }
    }

    @Test
    void tierOneEntitiesNeverExceedHardCeilingOfOnePointFive() {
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
        double t3Min = Double.POSITIVE_INFINITY;
        double t2Max = Double.NEGATIVE_INFINITY;
        double t2Min = Double.POSITIVE_INFINITY;
        double t1Max = Double.NEGATIVE_INFINITY;
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            switch (entity.tier()) {
                case T3 -> t3Min = Math.min(t3Min, entity.baseWeight());
                case T2 -> {
                    t2Max = Math.max(t2Max, entity.baseWeight());
                    t2Min = Math.min(t2Min, entity.baseWeight());
                }
                case T1 -> t1Max = Math.max(t1Max, entity.baseWeight());
                default -> throw new AssertionError("unexpected tier " + entity.tier());
            }
        }
        assertTrue(t3Min > t2Max, "T3 base weights must strictly exceed T2");
        assertTrue(t2Min > t1Max, "T2 base weights must strictly exceed T1");
    }

    @Test
    void entityIdSetIsExactlyEnt001ThroughEnt086() {
        Set<String> expected = new TreeSet<>();
        for (int i = 1; i <= 86; i++) {
            expected.add(String.format("ENT-%03d", i));
        }
        assertEquals(expected, registry.entityIds());
    }
}
