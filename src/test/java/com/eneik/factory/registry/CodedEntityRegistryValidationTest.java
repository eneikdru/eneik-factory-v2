package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry's code validation.
 *
 * <p>These tests deliberately feed malformed coded ids and assert that the registry refuses them
 * rather than silently resolving to a neighbouring entity. A registry that only passes on valid
 * input has not been shown to reject invalid input.
 */
class CodedEntityRegistryValidationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void rejectsMalformedCodedIds() {
        String[] malformed = {
            "",
            " ",
            "ENT",
            "ENT-",
            "ENT-1",
            "ENT-01",
            "ENT-0001",
            "ent-042",
            "ENT-042 ",
            " ENT-042",
            "ENT_042",
            "ENT-04X",
            "ENT-+42",
            "ENT--42",
            "ENT-999",
            "ENT-000",
            "ENT-087",
        };
        for (String candidate : malformed) {
            assertFalse(
                registry.resolve(candidate).isFound(),
                "registry must not resolve malformed coded id: " + candidate);
        }
    }

    @Test
    void rejectsNullCodedIdWithoutThrowing() {
        assertFalse(registry.resolve(null).isFound());
    }

    @Test
    void acceptsEveryWellFormedCodedIdInRange() {
        for (int i = 1; i <= 86; i++) {
            String codedId = String.format("ENT-%03d", i);
            EntityResolution resolution = registry.resolve(codedId);
            assertTrue(resolution.isFound(), "registry must resolve well-formed id: " + codedId);
            assertEquals(codedId, resolution.entity().orElseThrow().entityId());
        }
    }

    @Test
    void everyResolvedEntityHasConsistentTierWeights() {
        for (String codedId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(codedId).entity().orElseThrow();
            assertTrue(
                entity.baseWeight() <= entity.weightCeiling(),
                "base weight must not exceed ceiling for " + codedId);
            assertTrue(entity.baseWeight() > 0.0, "base weight must be positive for " + codedId);
            assertTrue(entity.weightCeiling() > 0.0, "ceiling must be positive for " + codedId);
        }
    }

    @Test
    void tierOneNeverExceedsHardCeilingOfOnePointFive() {
        for (String codedId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(codedId).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(
                    entity.weightCeiling() <= 1.5,
                    "T1 ceiling must never exceed 1.5 for " + codedId);
                assertTrue(
                    entity.baseWeight() <= 1.5,
                    "T1 base weight must never exceed 1.5 for " + codedId);
            }
        }
    }

    @Test
    void entityIdsAreImmutableAcrossCalls() {
        assertThrows(
            UnsupportedOperationException.class,
            () -> registry.entityIds().add("ENT-999"));
    }
}
