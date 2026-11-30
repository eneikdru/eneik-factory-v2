package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry.
 *
 * <p>These tests deliberately try to break the registry's guarantees: that no plaintext name is
 * representable, that T1 can never exceed its 1.5 ceiling, and that the canonical registry covers
 * exactly 86 entities. A green run here is a failed attempt at falsification, not a proof of
 * correctness.
 */
class EntityRegistryFalsificationTest {

    private final EntityRegistry registry = EntityRegistry.canonical();

    @Test
    void entityRecordExposesNoPlaintextNameField() {
        Set<String> forbidden = new TreeSet<>();
        forbidden.add("name");
        forbidden.add("realname");
        forbidden.add("personalname");
        forbidden.add("displayname");

        for (java.lang.reflect.Field field : EntityRecord.class.getDeclaredFields()) {
            String lower = field.getName().toLowerCase(java.util.Locale.ROOT);
            assertFalse(
                    forbidden.contains(lower),
                    "EntityRecord must not expose a plaintext name field: " + field.getName());
        }
    }

    @Test
    void t1EffectiveWeightNeverExceedsCeiling() {
        for (String entityId : registry.entityIds()) {
            EntityRecord record = registry.lookup(entityId).record().orElseThrow();
            if (record.tier() == Tier.T1) {
                assertTrue(
                        record.effectiveWeight() <= Tier.T1.ceiling(),
                        "T1 effective weight must never exceed 1.5 for " + entityId);
            }
        }
    }

    @Test
    void canonicalRegistryCoversExactly86Entities() {
        assertEquals(86, registry.entityIds().size());
        assertEquals(EntityRegistry.ENTITY_COUNT, registry.entityIds().size());
    }

    @Test
    void everyEntityResolvesToItsOwnRecord() {
        for (String entityId : registry.entityIds()) {
            RegistryLookupResult result = registry.lookup(entityId);
            assertTrue(result.isFound(), "expected to resolve " + entityId);
            assertEquals(entityId, result.record().orElseThrow().entityId());
        }
    }
}
