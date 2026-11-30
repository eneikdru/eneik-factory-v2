package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry.
 *
 * <p>These tests deliberately probe the boundaries the acceptance criteria
 * depend on: every coded id resolves, unknown ids do not resolve, and no tier
 * can exceed its declared ceiling. They assert against the real
 * {@link EntityResolution} API rather than assuming a direct entity return.</p>
 */
class CodedEntityRegistryTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void canonicalRegistryExposesExactlyEightySixEntities() {
        assertEquals(86, registry.entityIds().size());
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, registry.entityIds().size());
    }

    @Test
    void everyCodedIdResolvesToAnEntity() {
        for (String id : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "coded id must resolve: " + id);
            Optional<CodedEntity> entity = resolution.entity();
            assertTrue(entity.isPresent(), "resolution must carry an entity for: " + id);
            assertEquals(id, entity.get().entityId());
        }
    }

    @Test
    void unknownCodedIdDoesNotResolve() {
        EntityResolution resolution = registry.resolve("ENT-999");
        assertFalse(resolution.isFound());
        assertFalse(resolution.entity().isPresent());
    }

    @Test
    void nullCodedIdDoesNotResolve() {
        EntityResolution resolution = registry.resolve(null);
        assertFalse(resolution.isFound());
    }

    @Test
    void noTierExceedsItsDeclaredCeiling() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            assertTrue(entity.baseWeight() <= entity.weightCeiling(),
                    "base weight must not exceed ceiling for " + id);
        }
    }

    @Test
    void tierOrderingIsT3ThenT2ThenT1() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
        assertTrue(Tier.T1.weightCeiling() <= 1.5d, "T1 hard ceiling must not exceed 1.5");
    }
}
