package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for coded entity id validation.
 *
 * <p>Proves the registry rejects malformed and unknown coded ids rather than silently resolving
 * them, and that the canonical registry contains exactly 86 entities.
 */
class CodedEntityRegistryValidationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void malformedCodedIdsAreRejected() {
        String[] malformed = {"", "ENT", "ENT-", "ENT-1", "ENT-0001", "ent-042", "ENT-042 ", " ENT-042"};
        for (String id : malformed) {
            assertFalse(
                    registry.resolve(id).isFound(),
                    "malformed coded id must not resolve: '" + id + "'");
        }
    }

    @Test
    void unknownButWellFormedCodedIdsAreRejected() {
        assertFalse(registry.resolve("ENT-000").isFound());
        assertFalse(registry.resolve("ENT-087").isFound());
        assertFalse(registry.resolve("ENT-999").isFound());
    }

    @Test
    void canonicalRegistryContainsExactly86Entities() {
        assertTrue(registry.entityIds().size() == 86, "canonical registry must contain 86 entities");
    }
}
