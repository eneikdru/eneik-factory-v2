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
 * <p>These tests deliberately try to break the registry's invariants rather
 * than merely confirm the happy path: unknown ids, null ids, tier ceilings and
 * the absence of any real-name surface.</p>
 */
class CodedEntityRegistryTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void canonicalRegistryExposesExactlyEightySixEntities() {
        assertEquals(86, CodedEntityRegistry.ENTITY_COUNT);
        assertEquals(86, registry.entityIds().size());
    }

    @Test
    void everyEntityIdResolvesToAFoundRecord() {
        Set<String> ids = registry.entityIds();
        for (String id : ids) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "expected found for " + id);
            Optional<CodedEntity> entity = resolution.entity();
            assertTrue(entity.isPresent(), "expected entity for " + id);
            assertEquals(id, entity.get().entityId());
        }
    }

    @Test
    void unknownEntityIdYieldsNotFoundRatherThanException() {
        EntityResolution resolution = registry.resolve("ENT-999");
        assertFalse(resolution.isFound());
        assertFalse(resolution.entity().isPresent());
    }

    @Test
    void nullEntityIdYieldsNotFound() {
        EntityResolution resolution = registry.resolve(null);
        assertFalse(resolution.isFound());
        assertFalse(resolution.entity().isPresent());
    }

    @Test
    void tierCeilingsAreNeverExceededByBaseWeights() {
        for (Tier tier : Tier.values()) {
            assertTrue(
                    tier.baseWeight() <= tier.weightCeiling(),
                    "base weight must not exceed ceiling for " + tier);
        }
    }

    @Test
    void t1CeilingIsHardCappedAtOnePointFive() {
        assertEquals(1.5, Tier.T1.weightCeiling(), 0.0);
        assertEquals(1.0, Tier.T1.baseWeight(), 0.0);
    }

    @Test
    void tierOrderingIsStrictlyDescending() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
        assertTrue(Tier.T3.weightCeiling() > Tier.T2.weightCeiling());
        assertTrue(Tier.T2.weightCeiling() > Tier.T1.weightCeiling());
    }

    @Test
    void resolvedEntityCarriesNoRealNameSurface() {
        EntityResolution resolution = registry.resolve("ENT-001");
        assertTrue(resolution.isFound());
        CodedEntity entity = resolution.entity().orElseThrow();
        assertNotNull(entity.entityId());
        assertNotNull(entity.slotId());
        assertNotNull(entity.tier());
        assertTrue(entity.entityId().startsWith("ENT-"));
        assertTrue(entity.slotId().startsWith("SLOT-"));
    }
}
