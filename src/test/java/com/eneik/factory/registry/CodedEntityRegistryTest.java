package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry.
 *
 * <p>These tests deliberately probe the failure modes: unknown ids, null ids,
 * and the tier ceilings that must never be exceeded. A green run here is a
 * failed attempt to falsify the registry, not a proof of correctness.</p>
 */
class CodedEntityRegistryTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void canonicalRegistryExposesExactlyEightySixEntities() {
        Set<String> ids = registry.entityIds();
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, ids.size());
        assertTrue(ids.contains("ENT-001"));
        assertTrue(ids.contains("ENT-086"));
        assertFalse(ids.contains("ENT-087"));
    }

    @Test
    void knownCodeResolvesToItsRecord() {
        EntityResolution resolution = registry.resolve("ENT-001");
        assertTrue(resolution.isFound());
        Optional<CodedEntity> entity = resolution.entity();
        assertTrue(entity.isPresent());
        assertEquals("ENT-001", entity.get().entityId());
        assertEquals("SLOT-00", entity.get().slotId());
        assertEquals(Tier.T1, entity.get().tier());
    }

    @Test
    void unknownCodeYieldsNotFoundRatherThanException() {
        EntityResolution resolution = registry.resolve("ENT-999");
        assertFalse(resolution.isFound());
        assertFalse(resolution.entity().isPresent());
    }

    @Test
    void nullCodeYieldsNotFoundRatherThanNullPointer() {
        EntityResolution resolution = registry.resolve(null);
        assertFalse(resolution.isFound());
        assertFalse(resolution.entity().isPresent());
    }

    @Test
    void tierCeilingsAreNeverExceeded() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            assertNotNull(entity.tier());
            assertTrue(
                    entity.baseWeight() <= entity.weightCeiling(),
                    "base weight must not exceed ceiling for " + id);
            assertTrue(
                    entity.weightCeiling() <= entity.tier().weightCeiling(),
                    "ceiling must not exceed tier ceiling for " + id);
        }
    }

    @Test
    void tierAssignmentIsDeterministic() {
        CodedEntityRegistry second = CodedEntityRegistry.canonical();
        for (String id : registry.entityIds()) {
            assertEquals(
                    registry.resolve(id).entity().orElseThrow(),
                    second.resolve(id).entity().orElseThrow(),
                    "registry must be deterministic for " + id);
        }
    }
}
