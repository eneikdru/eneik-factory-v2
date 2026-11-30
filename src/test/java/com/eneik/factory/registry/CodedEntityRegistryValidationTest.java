package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests over the coded entity registry's code validation.
 *
 * <p>These tests attack the validation surface with malformed codes rather than confirming that a
 * well-formed code resolves. A registry that accepts a malformed code is a silent-corruption path:
 * the caller receives an entity that does not correspond to the requested identifier.
 */
class CodedEntityRegistryValidationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void rejectsCodesThatDoNotMatchTheCodedIdShape() {
        List<String> malformed = List.of(
                "",
                " ",
                "ENT",
                "ENT-",
                "ENT-1",
                "ENT-01",
                "ENT-0001",
                "ent-001",
                "ENT-001 ",
                " ENT-001",
                "ENT_001",
                "ENT-00A",
                "ENT--001",
                "XENT-001");

        for (String code : malformed) {
            assertFalse(
                    registry.resolve(code).isFound(),
                    "malformed code must not resolve: <" + code + ">");
        }
    }

    @Test
    void rejectsNullAndOutOfRangeCodes() {
        assertFalse(registry.resolve(null).isFound());
        assertFalse(registry.resolve("ENT-000").isFound());
        assertFalse(registry.resolve("ENT-087").isFound());
        assertFalse(registry.resolve("ENT-999").isFound());
    }

    @Test
    void everyEnumeratedCodeResolvesToItself() {
        for (String code : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(code);
            assertTrue(resolution.isFound(), "enumerated code must resolve: " + code);
            assertEquals(code, resolution.entity().orElseThrow().entityId());
        }
    }

    @Test
    void entityIdsViewIsImmutable() {
        assertThrows(
                UnsupportedOperationException.class,
                () -> registry.entityIds().add("ENT-999"));
    }
}
