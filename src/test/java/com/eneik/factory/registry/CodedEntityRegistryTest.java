package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry.
 *
 * <p>These tests deliberately try to break the registry's code validation:
 * unknown codes, null codes, malformed codes and out-of-range codes must all
 * resolve to a not-found result rather than throwing or silently returning a
 * neighbouring entity.</p>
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
        for (String entityId : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(entityId);
            assertTrue(resolution.isFound(), "expected " + entityId + " to resolve");
            assertEquals(entityId, resolution.entity().orElseThrow().entityId());
        }
    }

    @Test
    void firstAndLastCodedIdsAreStable() {
        assertTrue(registry.resolve("ENT-001").isFound());
        assertTrue(registry.resolve("ENT-086").isFound());
        assertFalse(registry.resolve("ENT-000").isFound());
        assertFalse(registry.resolve("ENT-087").isFound());
    }

    @Test
    void unknownCodeIsNotFoundRatherThanAnException() {
        EntityResolution resolution = registry.resolve("ENT-999");
        assertFalse(resolution.isFound());
        assertTrue(resolution.entity().isEmpty());
    }

    @Test
    void nullCodeIsNotFoundRatherThanNullPointer() {
        EntityResolution resolution = registry.resolve(null);
        assertFalse(resolution.isFound());
    }

    @Test
    void malformedCodesAreRejected() {
        String[] malformed = {
            "", "ENT", "ENT-", "ENT-1", "ENT-0001", "ent-001", "ENT-001 ", " ENT-001", "ENT_001"
        };
        for (String candidate : malformed) {
            assertFalse(
                registry.resolve(candidate).isFound(),
                "malformed code must not resolve: '" + candidate + "'"
            );
        }
    }

    @Test
    void tierCeilingsMatchTheDeclaredWeightModel() {
        assertEquals(1.0, Tier.T1.baseWeight(), 0.0);
        assertEquals(1.5, Tier.T1.weightCeiling(), 0.0);
        assertEquals(2.5, Tier.T2.baseWeight(), 0.0);
        assertEquals(4.0, Tier.T2.weightCeiling(), 0.0);
        assertEquals(5.0, Tier.T3.baseWeight(), 0.0);
        assertEquals(8.0, Tier.T3.weightCeiling(), 0.0);
    }

    @Test
    void noEntityEverExceedsItsTierCeiling() {
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            assertTrue(
                entity.baseWeight() <= entity.weightCeiling(),
                entityId + " base weight exceeds its ceiling"
            );
            assertTrue(
                entity.baseWeight() <= entity.tier().weightCeiling(),
                entityId + " base weight exceeds its tier ceiling"
            );
        }
    }

    @Test
    void tierOrderingIsStrictlyMonotonic() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
        assertTrue(Tier.T3.weightCeiling() > Tier.T2.weightCeiling());
        assertTrue(Tier.T2.weightCeiling() > Tier.T1.weightCeiling());
    }

    @Test
    void everyEntityCarriesASlotInRange() {
        Set<String> slots = new java.util.TreeSet<>();
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            assertNotNull(entity.slotId());
            assertTrue(
                entity.slotId().matches("SLOT-0[0-9]|SLOT-1[0-2]"),
                "slot out of range: " + entity.slotId()
            );
            slots.add(entity.slotId());
        }
        assertEquals(CodedEntityRegistry.SLOT_COUNT, slots.size());
    }

    @Test
    void entityIdsViewIsImmutable() {
        Set<String> ids = registry.entityIds();
        try {
            ids.add("ENT-999");
        } catch (UnsupportedOperationException expected) {
            return;
        }
        assertFalse(ids.contains("ENT-999"), "entityIds() must not be mutable");
    }
}
