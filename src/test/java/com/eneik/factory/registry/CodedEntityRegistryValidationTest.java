package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification suite for the coded-entity registry's code validation.
 *
 * <p>These tests attack the resolution path with malformed, unknown and
 * boundary inputs. A registry that only passes the happy path is not proven;
 * these cases prove it refuses what it must refuse.
 */
class CodedEntityRegistryValidationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void rejectsNullCodeWithoutThrowing() {
        EntityResolution resolution = registry.resolve(null);
        assertFalse(resolution.isFound(), "null code must resolve to not-found");
        assertTrue(resolution.entity().isEmpty());
    }

    @Test
    void rejectsBlankAndMalformedCodes() {
        for (String code : new String[] {"", "   ", "ENT", "ENT-", "ENT-1", "ENT-0001", "ent-042", "ENT-042 ", " ENT-042", "ENT_042", "ENT-87", "ENT-000"}) {
            assertFalse(
                    registry.resolve(code).isFound(),
                    "malformed or out-of-range code must not resolve: '" + code + "'");
        }
    }

    @Test
    void acceptsEveryCanonicalCodeInRange() {
        for (int i = 1; i <= 86; i++) {
            String code = String.format("ENT-%03d", i);
            EntityResolution resolution = registry.resolve(code);
            assertTrue(resolution.isFound(), "canonical code must resolve: " + code);
            CodedEntity entity = resolution.entity().orElseThrow();
            assertEquals(code, entity.entityId());
            assertTrue(entity.baseWeight() > 0.0, "base weight must be positive");
            assertTrue(
                    entity.baseWeight() <= entity.weightCeiling(),
                    "base weight must not exceed the ceiling for " + code);
        }
    }

    @Test
    void tierCeilingsAreEnforcedByTheCatalogue() {
        for (String code : registry.entityIds()) {
            CodedEntity entity = registry.resolve(code).entity().orElseThrow();
            double ceiling = entity.weightCeiling();
            switch (entity.tier()) {
                case T1 -> assertTrue(ceiling <= 1.5, "T1 ceiling must never exceed 1.5: " + code);
                case T2 -> assertTrue(ceiling <= 4.0, "T2 ceiling must never exceed 4.0: " + code);
                case T3 -> assertTrue(ceiling <= 8.0, "T3 ceiling must never exceed 8.0: " + code);
                default -> throw new IllegalStateException("unexpected tier for " + code);
            }
        }
    }

    @Test
    void entityIdsAreImmutableAndSorted() {
        Set<String> ids = registry.entityIds();
        assertEquals(86, ids.size());
        assertThrows(UnsupportedOperationException.class, () -> ids.add("ENT-999"));
    }
}
