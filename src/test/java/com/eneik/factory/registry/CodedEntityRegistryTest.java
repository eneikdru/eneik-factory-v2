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
 * than merely confirm a happy path: unknown codes, null codes, tier ceilings
 * and the fixed entity count are all probed for a counterexample.</p>
 */
class CodedEntityRegistryTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void canonicalRegistryExposesExactlyEightySixEntities() {
        assertEquals(86, CodedEntityRegistry.ENTITY_COUNT);
        assertEquals(86, registry.entityIds().size());
    }

    @Test
    void everyCodedIdResolvesToItself() {
        Set<String> ids = registry.entityIds();
        for (String id : ids) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "expected " + id + " to resolve");
            Optional<CodedEntity> entity = resolution.entity();
            assertTrue(entity.isPresent(), "expected entity payload for " + id);
            assertEquals(id, entity.get().entityId());
        }
    }

    @Test
    void unknownCodeIsNotFoundRatherThanThrowing() {
        EntityResolution resolution = registry.resolve("ENT-999");
        assertFalse(resolution.isFound());
        assertFalse(resolution.entity().isPresent());
    }

    @Test
    void nullCodeIsNotFoundRatherThanThrowing() {
        EntityResolution resolution = registry.resolve(null);
        assertFalse(resolution.isFound());
        assertFalse(resolution.entity().isPresent());
    }

    @Test
    void tierOneNeverExceedsItsHardCeiling() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(
                        entity.weightCeiling() <= 1.5,
                        "T1 ceiling must never exceed 1.5 but " + id + " had " + entity.weightCeiling());
                assertTrue(
                        entity.baseWeight() <= entity.weightCeiling(),
                        "base weight must not exceed ceiling for " + id);
            }
        }
    }

    @Test
    void tierOrderingIsStrictlyDescending() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
        assertTrue(Tier.T3.weightCeiling() > Tier.T2.weightCeiling());
        assertTrue(Tier.T2.weightCeiling() > Tier.T1.weightCeiling());
    }

    @Test
    void everyEntityCarriesASlotAndNonNullTier() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            assertNotNull(entity.slotId(), "slot must be present for " + id);
            assertNotNull(entity.tier(), "tier must be present for " + id);
            assertTrue(entity.slotId().startsWith("SLOT-"), "unexpected slot id " + entity.slotId());
        }
    }
}
