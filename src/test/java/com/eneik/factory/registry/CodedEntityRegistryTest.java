package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry.
 *
 * <p>The registry is the only place downstream code can learn an entity's
 * tier and weight. These tests try to break the two invariants that matter:
 * the T1 hard ceiling of 1.5 must hold under any runtime multiplier, and the
 * registry must never expose anything but coded identifiers.</p>
 */
class CodedEntityRegistryTest {

    private static final double T1_CEILING = 1.5;

    @Test
    void registryContainsExactlyEightySixEntities() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        assertEquals(86, registry.entityIds().size());
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, registry.entityIds().size());
    }

    @Test
    void everyEntityResolvesToACodedRecord() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        for (String id : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "expected " + id + " to resolve");
            CodedEntity entity = resolution.entity().orElseThrow();
            assertEquals(id, entity.entityId());
            assertTrue(entity.slotId().startsWith("SLOT-"));
        }
    }

    @Test
    void unknownAndNullIdsResolveToNotFound() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        assertFalse(registry.resolve("ENT-999").isFound());
        assertFalse(registry.resolve(null).isFound());
        assertFalse(registry.resolve("").isFound());
    }

    @Test
    void t1NeverExceedsCeilingUnderAnyRuntimeMultiplier() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        double[] multipliers = {0.0, 0.5, 1.0, 1.5, 2.0, 10.0, 1_000.0, Double.MAX_VALUE};
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() != Tier.T1) {
                continue;
            }
            for (double multiplier : multipliers) {
                double effective = Math.min(entity.weightCeiling(), entity.baseWeight() * multiplier);
                assertTrue(
                        effective <= T1_CEILING,
                        "T1 entity " + id + " exceeded 1.5 at multiplier " + multiplier
                                + " (effective=" + effective + ")");
            }
        }
    }

    @Test
    void tierOrderingIsStrict() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
        assertTrue(Tier.T3.weightCeiling() > Tier.T2.weightCeiling());
        assertTrue(Tier.T2.weightCeiling() > Tier.T1.weightCeiling());
    }

    @Test
    void registryExposesOnlyCodedIdentifiers() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        Set<String> ids = registry.entityIds();
        for (String id : ids) {
            assertTrue(id.matches("ENT-\\d{3}"), "unexpected identifier shape: " + id);
        }
    }
}
