package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Falsification suite for the coded entity registry.
 *
 * <p>Popper D008: the registry must be proven to reject unknown codes and to
 * keep every tier inside its hard ceiling, rather than merely proven to
 * resolve the happy path. The registry exposes coded ids only; no test here
 * asserts on any real name.</p>
 */
class CodedEntityRegistryFalsificationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    @DisplayName("registry holds exactly 86 coded entities")
    void registryHasExpectedSize() {
        assertEquals(86, registry.entityIds().size());
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, registry.entityIds().size());
    }

    @Test
    @DisplayName("unknown coded id resolves to not-found, never throws")
    void unknownCodeIsNotFound() {
        assertFalse(registry.resolve("ENT-999").isFound());
        assertFalse(registry.resolve("not-a-code").isFound());
        assertFalse(registry.resolve(null).isFound());
    }

    @Test
    @DisplayName("every coded id resolves to a record whose weight never exceeds its tier ceiling")
    void weightsNeverExceedCeiling() {
        Set<String> ids = registry.entityIds();
        for (String id : ids) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "known id must resolve: " + id);
            CodedEntity entity = resolution.entity().orElseThrow();
            assertTrue(entity.baseWeight() <= entity.weightCeiling(),
                    "base weight must not exceed ceiling for " + id);
            assertTrue(entity.baseWeight() <= entity.tier().weightCeiling(),
                    "base weight must not exceed tier ceiling for " + id);
        }
    }

    @Test
    @DisplayName("T1 never exceeds its hard ceiling of 1.5")
    void t1CeilingIsHard() {
        assertEquals(1.5, Tier.T1.weightCeiling(), 0.0);
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(entity.weightCeiling() <= 1.5,
                        "T1 ceiling must never exceed 1.5 for " + id);
            }
        }
    }

    @Test
    @DisplayName("tier ordering is strict: T3 > T2 > T1 by base weight")
    void tierOrderingIsStrict() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
    }
}
