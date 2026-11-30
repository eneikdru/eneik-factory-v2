package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Falsification suite for the coded entity registry and its tier ceilings.
 *
 * <p>The registry is the only source of entity identity exposed to weighting
 * code. These tests try to break the two invariants the epic depends on:
 * (1) T1 can never exceed its hard ceiling of 1.5, and (2) the registry holds
 * no real-name field by construction.</p>
 */
class CodedEntityRegistryFalsificationTest {

    @Test
    @DisplayName("T1 hard ceiling is 1.5 and no T1 entity can exceed it")
    void t1NeverExceedsCeiling() {
        assertEquals(1.5, Tier.T1.weightCeiling(), 1e-9,
                "T1 hard ceiling must be exactly 1.5");

        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(entity.baseWeight() <= 1.5,
                        id + " T1 base weight exceeds 1.5: " + entity.baseWeight());
                assertTrue(entity.weightCeiling() <= 1.5,
                        id + " T1 ceiling exceeds 1.5: " + entity.weightCeiling());
            }
        }
    }

    @Test
    @DisplayName("tier ordering is strict: T3 > T2 > T1 on both base and ceiling")
    void tierOrderingIsStrict() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight(), "T3 base must exceed T2");
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight(), "T2 base must exceed T1");
        assertTrue(Tier.T3.weightCeiling() > Tier.T2.weightCeiling(), "T3 ceiling must exceed T2");
        assertTrue(Tier.T2.weightCeiling() > Tier.T1.weightCeiling(), "T2 ceiling must exceed T1");
    }

    @Test
    @DisplayName("registry resolves exactly 86 coded entities across 13 slots")
    void registryHasExpectedShape() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        Set<String> ids = registry.entityIds();

        assertEquals(CodedEntityRegistry.ENTITY_COUNT, ids.size(),
                "registry must hold exactly 86 entities");
        assertEquals(86, ids.size(), "entity count constant must be 86");
        assertTrue(ids.contains("ENT-001"), "first coded id must resolve");
        assertTrue(ids.contains("ENT-086"), "last coded id must resolve");

        Set<String> slots = new java.util.TreeSet<>();
        for (String id : ids) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            slots.add(entity.slotId());
        }
        assertEquals(CodedEntityRegistry.SLOT_COUNT, slots.size(),
                "registry must span exactly 13 slots");
    }

    @Test
    @DisplayName("unknown and null ids resolve to not-found rather than throwing")
    void unknownIdsResolveToNotFound() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();

        assertFalse(registry.resolve("ENT-999").isFound(), "unknown id must not be found");
        assertFalse(registry.resolve(null).isFound(), "null id must not be found");
        assertFalse(registry.resolve("").isFound(), "empty id must not be found");
        assertTrue(registry.resolve("ENT-001").isFound(), "known id must be found");
    }

    @Test
    @DisplayName("coded entities expose no real-name accessor")
    void codedEntityExposesNoRealName() {
        for (java.lang.reflect.Method method : CodedEntity.class.getDeclaredMethods()) {
            String name = method.getName().toLowerCase(java.util.Locale.ROOT);
            assertFalse(name.contains("realname") || name.contains("personname")
                            || name.contains("displayname"),
                    "CodedEntity must not expose a real-name accessor: " + method.getName());
        }
        CodedEntity entity = CodedEntityRegistry.canonical()
                .resolve("ENT-001").entity().orElseThrow();
        assertNotNull(entity.entityId(), "entity id must be present");
        assertTrue(entity.entityId().startsWith("ENT-"),
                "entity id must be a coded id, not a name");
    }
}
