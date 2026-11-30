package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry's code validation.
 *
 * <p>These tests deliberately feed malformed, boundary and adversarial coded ids to the registry
 * and assert that it refuses them rather than silently resolving to a neighbouring entity. A
 * registry that only passes the happy-path test is not proven correct; it is only proven
 * un-falsified on one input.
 */
class CodedEntityRegistryFalsificationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void rejectsMalformedCodedIdsInsteadOfResolvingThem() {
        String[] malformed = {
            "",
            " ",
            "ENT",
            "ENT-",
            "ENT-1",
            "ENT-01",
            "ENT-001",
            "ENT-0001",
            "ENT-0866",
            "ent-042",
            "Ent-042",
            " ENT-042",
            "ENT-042 ",
            "ENT-042\n",
            "ENT_042",
            "ENT 042",
            "ENT-+42",
            "ENT--42",
            "ENT-4a2",
            "XENT-042",
            "ENT-042-EXTRA"
        };
        for (String candidate : malformed) {
            EntityResolution resolution = registry.resolve(candidate);
            assertFalse(
                resolution.isFound(),
                "registry must not resolve malformed coded id: <" + candidate + ">");
            assertTrue(
                resolution.entity().isEmpty(),
                "malformed coded id must not yield an entity: <" + candidate + ">");
        }
    }

    @Test
    void rejectsOutOfRangeNumericSuffixesAtBothBoundaries() {
        assertFalse(registry.resolve("ENT-000").isFound(), "ENT-000 is below the first entity");
        assertFalse(registry.resolve("ENT-087").isFound(), "ENT-087 is above the last entity");
        assertFalse(registry.resolve("ENT-999").isFound(), "ENT-999 is far above the last entity");
        assertTrue(registry.resolve("ENT-001").isFound(), "ENT-001 is the lower boundary");
        assertTrue(registry.resolve("ENT-086").isFound(), "ENT-086 is the upper boundary");
    }

    @Test
    void rejectsNullAndNonStringLikeInputsWithoutThrowing() {
        assertFalse(registry.resolve(null).isFound());
        assertFalse(registry.resolve("\u0000").isFound());
        assertFalse(registry.resolve("\uD83D\uDE00").isFound());
    }

    @Test
    void everyEnumeratedIdResolvesBackToItself() {
        Set<String> ids = registry.entityIds();
        assertEquals(86, ids.size(), "canonical registry must enumerate exactly 86 entities");
        for (String id : ids) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "enumerated id must resolve: " + id);
            assertEquals(
                id,
                resolution.entity().orElseThrow().entityId(),
                "resolution must round-trip the enumerated id");
        }
    }

    @Test
    void enumeratedIdsAreStrictlyAscendingAndUnique() {
        Set<String> sorted = new TreeSet<>(registry.entityIds());
        assertEquals(sorted, registry.entityIds(), "entityIds() must be a sorted, duplicate-free set");
        assertEquals(86, sorted.size());
    }

    @Test
    void tierCeilingsAreNeverExceededByBaseWeights() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            assertTrue(
                entity.baseWeight() <= entity.weightCeiling(),
                "base weight must not exceed ceiling for " + id);
            assertTrue(entity.baseWeight() > 0.0, "base weight must be positive for " + id);
        }
    }

    @Test
    void tierOneEntitiesNeverExceedTheHardCeilingOfOnePointFive() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(
                    entity.weightCeiling() <= 1.5,
                    "T1 ceiling must never exceed 1.5 for " + id);
                assertTrue(
                    entity.baseWeight() <= 1.5,
                    "T1 base weight must never exceed 1.5 for " + id);
            }
        }
    }

    @Test
    void canonicalRegistryIsNotMutableThroughResolutionResults() {
        CodedEntity first = registry.resolve("ENT-042").entity().orElseThrow();
        CodedEntity second = registry.resolve("ENT-042").entity().orElseThrow();
        assertEquals(first, second);
        assertThrows(
            UnsupportedOperationException.class,
            () -> registry.entityIds().add("ENT-999"),
            "entityIds() must expose an unmodifiable view");
    }
}
