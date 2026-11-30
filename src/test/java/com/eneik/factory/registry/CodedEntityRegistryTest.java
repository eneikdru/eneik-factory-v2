package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for the coded entity registry.
 *
 * <p>The registry is the only surface that maps coded identifiers to slots and
 * tiers, so its determinism is the precondition for the zero-leak guarantee:
 * if the mapping drifted between builds, downstream ranking would silently
 * change and the guard's blind comparison would no longer describe the same
 * entities.</p>
 */
class CodedEntityRegistryTest {

    @Test
    void canonicalRegistryCoversEveryCodedEntity() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        Set<String> ids = registry.entityIds();

        assertEquals(CodedEntityRegistry.ENTITY_COUNT, ids.size());
        assertTrue(ids.contains("ENT-001"));
        assertTrue(ids.contains("ENT-086"));
        assertFalse(ids.contains("ENT-000"));
        assertFalse(ids.contains("ENT-087"));
    }

    @Test
    void everyEntityResolvesToItself() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();

        for (String id : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "expected to resolve " + id);
            CodedEntity entity = resolution.entity().orElseThrow();
            assertEquals(id, entity.entityId());
        }
    }

    @Test
    void slotsAreDistributedRoundRobin() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();

        assertEquals("SLOT-00", registry.resolve("ENT-001").entity().orElseThrow().slotId());
        assertEquals("SLOT-12", registry.resolve("ENT-013").entity().orElseThrow().slotId());
        assertEquals("SLOT-00", registry.resolve("ENT-014").entity().orElseThrow().slotId());
    }

    @Test
    void tiersFollowTheDeclaredBands() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();

        assertEquals(Tier.T1, registry.resolve("ENT-001").entity().orElseThrow().tier());
        assertEquals(Tier.T1, registry.resolve("ENT-030").entity().orElseThrow().tier());
        assertEquals(Tier.T2, registry.resolve("ENT-031").entity().orElseThrow().tier());
        assertEquals(Tier.T2, registry.resolve("ENT-060").entity().orElseThrow().tier());
        assertEquals(Tier.T3, registry.resolve("ENT-061").entity().orElseThrow().tier());
        assertEquals(Tier.T3, registry.resolve("ENT-086").entity().orElseThrow().tier());
    }

    @Test
    void baseWeightAndCeilingComeFromTheTier() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();

        CodedEntity t1 = registry.resolve("ENT-001").entity().orElseThrow();
        assertEquals(Tier.T1.baseWeight(), t1.baseWeight(), 0.0);
        assertEquals(Tier.T1.weightCeiling(), t1.weightCeiling(), 0.0);

        CodedEntity t3 = registry.resolve("ENT-086").entity().orElseThrow();
        assertEquals(Tier.T3.baseWeight(), t3.baseWeight(), 0.0);
        assertEquals(Tier.T3.weightCeiling(), t3.weightCeiling(), 0.0);
    }

    @Test
    void unknownIdsYieldNotFoundRatherThanThrowing() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();

        assertFalse(registry.resolve("ENT-999").isFound());
        assertFalse(registry.resolve(null).isFound());
        assertTrue(registry.resolve("ENT-999").entity().isEmpty());
    }

    @Test
    void canonicalRegistryIsDeterministicAcrossBuilds() {
        CodedEntityRegistry first = CodedEntityRegistry.canonical();
        CodedEntityRegistry second = CodedEntityRegistry.canonical();

        assertEquals(first.entityIds(), second.entityIds());
        for (String id : first.entityIds()) {
            CodedEntity a = first.resolve(id).entity().orElseThrow();
            CodedEntity b = second.resolve(id).entity().orElseThrow();
            assertEquals(a, b, "registry record drifted for " + id);
        }
    }

    @Test
    void entityIdsAreSortedAscending() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        String previous = null;
        for (String id : registry.entityIds()) {
            assertNotNull(id);
            if (previous != null) {
                assertTrue(previous.compareTo(id) < 0, "ids must be strictly ascending");
            }
            previous = id;
        }
    }
}
