package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification-oriented validation of the coded entity registry.
 *
 * <p>These tests deliberately probe the registry's code validation and tier
 * invariants rather than only confirming the happy path. They never reference
 * a plaintext blocked name: the registry is exercised purely through its
 * public coded-id surface.
 */
class CodedEntityRegistryValidationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void everyEnumeratedCodeResolvesToAnEntity() {
        Set<String> ids = registry.entityIds();
        assertFalse(ids.isEmpty());
        for (String id : ids) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "expected resolvable code: " + id);
            CodedEntity entity = resolution.entity().orElseThrow();
            assertEquals(id, entity.entityId());
            assertNotNull(entity.slotId());
            assertNotNull(entity.tier());
        }
    }

    @Test
    void tierCeilingsRespectT3GreaterThanT2GreaterThanT1() {
        double t3Ceiling = 0.0d;
        double t2Ceiling = 0.0d;
        double t1Ceiling = 0.0d;
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            switch (entity.tier()) {
                case T3:
                    t3Ceiling = Math.max(t3Ceiling, entity.weightCeiling());
                    break;
                case T2:
                    t2Ceiling = Math.max(t2Ceiling, entity.weightCeiling());
                    break;
                case T1:
                    t1Ceiling = Math.max(t1Ceiling, entity.weightCeiling());
                    break;
                default:
                    throw new AssertionError("unexpected tier: " + entity.tier());
            }
        }
        assertTrue(t3Ceiling > t2Ceiling, "T3 ceiling must exceed T2 ceiling");
        assertTrue(t2Ceiling > t1Ceiling, "T2 ceiling must exceed T1 ceiling");
    }

    @Test
    void t1NeverExceedsHardCeiling() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(
                        entity.weightCeiling() <= 1.5d,
                        "T1 ceiling must never exceed 1.5 for " + id);
            }
        }
    }

    @Test
    void baseWeightNeverExceedsCeiling() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            assertTrue(
                    entity.baseWeight() <= entity.weightCeiling(),
                    "base weight must not exceed ceiling for " + id);
        }
    }

    @Test
    void malformedCodesAreRejectedWithoutException() {
        assertFalse(registry.resolve("").isFound());
        assertFalse(registry.resolve("ENT-0").isFound());
        assertFalse(registry.resolve("ENT-0000").isFound());
        assertFalse(registry.resolve("ent-042").isFound());
        assertFalse(registry.resolve("ENT-087").isFound());
    }
}
