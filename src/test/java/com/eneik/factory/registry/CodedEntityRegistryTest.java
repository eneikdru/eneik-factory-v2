package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification-oriented tests for {@link CodedEntityRegistry}.
 *
 * <p>These tests deliberately probe the boundaries the registry must hold:
 * exact entity count, deterministic slot assignment, tier ceilings, and
 * graceful not-found behaviour for unknown or null ids.
 */
class CodedEntityRegistryTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void canonicalRegistryExposesExactlyEightySixEntities() {
        Set<String> ids = registry.entityIds();
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, ids.size());
        assertTrue(ids.contains("ENT-001"));
        assertTrue(ids.contains("ENT-086"));
        assertFalse(ids.contains("ENT-000"));
        assertFalse(ids.contains("ENT-087"));
    }

    @Test
    void everyEntityResolvesToItselfWithMatchingId() {
        for (String id : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "expected found for " + id);
            CodedEntity entity = resolution.entity().orElseThrow();
            assertEquals(id, entity.entityId());
            assertNotNull(entity.slotId());
            assertNotNull(entity.tier());
        }
    }

    @Test
    void slotAssignmentIsDeterministicAndCyclesAcrossThirteenSlots() {
        CodedEntity first = registry.resolve("ENT-001").entity().orElseThrow();
        CodedEntity fourteenth = registry.resolve("ENT-014").entity().orElseThrow();
        assertEquals(first.slotId(), fourteenth.slotId());
        assertEquals("SLOT-00", first.slotId());
        assertEquals("SLOT-12", registry.resolve("ENT-013").entity().orElseThrow().slotId());
    }

    @Test
    void tierBoundariesAreEnforcedAtThirtyAndSixty() {
        assertEquals(Tier.T1, registry.resolve("ENT-030").entity().orElseThrow().tier());
        assertEquals(Tier.T2, registry.resolve("ENT-031").entity().orElseThrow().tier());
        assertEquals(Tier.T2, registry.resolve("ENT-060").entity().orElseThrow().tier());
        assertEquals(Tier.T3, registry.resolve("ENT-061").entity().orElseThrow().tier());
    }

    @Test
    void unknownIdResolvesToNotFoundRatherThanThrowing() {
        EntityResolution resolution = registry.resolve("ENT-999");
        assertFalse(resolution.isFound());
        assertTrue(resolution.entity().isEmpty());
    }

    @Test
    void nullIdResolvesToNotFoundRatherThanNullDereference() {
        EntityResolution resolution = registry.resolve(null);
        assertFalse(resolution.isFound());
        assertTrue(resolution.entity().isEmpty());
    }
}
