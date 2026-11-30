package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry (BARCAN-TAG-06).
 *
 * <p>These tests try to break the registry's invariants rather than merely
 * confirm a happy path: the canonical registry must expose exactly the coded
 * entity count, every entity must resolve, and unknown codes must yield a
 * not-found result instead of throwing.
 */
class TierWeightCeilingFalsificationTest {

    @Test
    void canonicalRegistryExposesEveryCodedEntity() {
        EntityRegistry registry = EntityRegistry.canonical();
        assertEquals(EntityRegistry.ENTITY_COUNT, registry.entityIds().size());
    }

    @Test
    void everyCodedEntityResolves() {
        EntityRegistry registry = EntityRegistry.canonical();
        for (String entityId : registry.entityIds()) {
            RegistryLookupResult result = registry.lookup(entityId);
            assertNotNull(result);
            assertTrue(result.isFound(), "expected entity to resolve: " + entityId);
        }
    }

    @Test
    void unknownEntityDoesNotThrow() {
        EntityRegistry registry = EntityRegistry.canonical();
        RegistryLookupResult result = registry.lookup("ENT-999");
        assertNotNull(result);
        assertTrue(!result.isFound(), "unknown entity must not resolve");
    }

    @Test
    void entityIdsAreStableAcrossCalls() {
        EntityRegistry registry = EntityRegistry.canonical();
        assertEquals(registry.entityIds(), registry.entityIds());
    }
}
