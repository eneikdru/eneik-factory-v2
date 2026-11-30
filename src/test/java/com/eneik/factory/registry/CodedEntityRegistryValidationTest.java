package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry's code validation.
 *
 * <p>Each test supplies an input that a permissive implementation would accept and requires the
 * registry to reject it. A registry that only passes the happy path is not verified.
 */
class CodedEntityRegistryValidationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void rejectsNullCodedIdWithoutThrowing() {
        EntityResolution resolution = registry.resolve(null);
        assertFalse(resolution.isFound());
        assertTrue(resolution.entity().isEmpty());
    }

    @Test
    void rejectsEmptyCodedId() {
        assertFalse(registry.resolve("").isFound());
    }

    @Test
    void rejectsMalformedCodedIdShapes() {
        assertFalse(registry.resolve("ENT-1").isFound(), "ENT-1 is not zero-padded");
        assertFalse(registry.resolve("ENT-0001").isFound(), "ENT-0001 has too many digits");
        assertFalse(registry.resolve("ent-042").isFound(), "lowercase prefix must not resolve");
        assertFalse(registry.resolve("ENT_042").isFound(), "underscore separator must not resolve");
        assertFalse(registry.resolve(" ENT-042").isFound(), "leading whitespace must not resolve");
        assertFalse(registry.resolve("ENT-042 ").isFound(), "trailing whitespace must not resolve");
    }

    @Test
    void rejectsOutOfRangeCodedIds() {
        assertFalse(registry.resolve("ENT-000").isFound(), "ENT-000 is below the range");
        assertFalse(registry.resolve("ENT-087").isFound(), "ENT-087 is above the range");
        assertFalse(registry.resolve("ENT-999").isFound(), "ENT-999 is above the range");
    }

    @Test
    void everyEnumeratedIdResolvesToItself() {
        for (String id : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "enumerated id must resolve: " + id);
            assertEquals(id, resolution.entity().orElseThrow().entityId());
        }
    }

    @Test
    void entityIdsViewIsUnmodifiable() {
        assertThrows(UnsupportedOperationException.class, () -> registry.entityIds().add("ENT-999"));
    }
}
