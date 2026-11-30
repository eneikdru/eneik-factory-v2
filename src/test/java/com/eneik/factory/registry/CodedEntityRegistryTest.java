package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for {@link CodedEntityRegistry}.
 *
 * <p>These tests deliberately probe the failure modes: unknown codes, null
 * codes, malformed codes and tier ceilings. A registry that silently resolved
 * an unknown code, or that let a T1 entity exceed its hard ceiling, would be
 * caught here rather than only being shown to work on the happy path.</p>
 */
class CodedEntityRegistryTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void canonicalRegistryExposesExactlyEightySixEntities() {
        assertEquals(86, CodedEntityRegistry.ENTITY_COUNT);
        assertEquals(86, registry.entityIds().size());
    }

    @Test
    void knownCodeResolvesToItsRecord() {
        EntityResolution resolution = registry.resolve("ENT-001");
        assertTrue(resolution.isFound(), "ENT-001 must resolve");
        Optional<CodedEntity> entity = resolution.entity();
        assertTrue(entity.isPresent(), "found resolution must carry an entity");
        assertEquals("ENT-001", entity.get().entityId());
        assertEquals("SLOT-00", entity.get().slotId());
    }

    @Test
    void unknownCodeIsNotFoundRatherThanThrowing() {
        EntityResolution resolution = registry.resolve("ENT-999");
        assertFalse(resolution.isFound(), "ENT-999 must not resolve");
        assertFalse(resolution.entity().isPresent(), "not-found must carry no entity");
    }

    @Test
    void nullCodeIsNotFoundRatherThanNullDereference() {
        EntityResolution resolution = registry.resolve(null);
        assertFalse(resolution.isFound(), "null must not resolve");
    }

    @Test
    void malformedCodeIsNotFound() {
        assertFalse(registry.resolve("ENT-1").isFound(), "ENT-1 is not a valid code");
        assertFalse(registry.resolve("ent-001").isFound(), "codes are case-sensitive");
        assertFalse(registry.resolve("ENT-0001").isFound(), "ENT-0001 is not a valid code");
    }

    @Test
    void everyEntityCarriesAConsistentTierAndCeiling() {
        Set<String> ids = registry.entityIds();
        for (String id : ids) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), id + " must resolve");
            CodedEntity entity = resolution.entity().orElseThrow();
            assertNotNull(entity.tier(), id + " must carry a tier");
            assertEquals(entity.tier().baseWeight(), entity.baseWeight(), 0.0, id + " base weight must match tier");
            assertEquals(entity.tier().weightCeiling(), entity.weightCeiling(), 0.0, id + " ceiling must match tier");
        }
    }

    @Test
    void t1EntitiesNeverExceedTheirHardCeiling() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(
                        entity.weightCeiling() <= 1.5,
                        id + " is T1 and must never exceed the 1.5 hard ceiling");
            }
        }
    }
}
