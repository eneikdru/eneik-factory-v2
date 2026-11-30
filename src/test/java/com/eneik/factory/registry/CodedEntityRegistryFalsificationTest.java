package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for coded entity validation in the registry.
 *
 * <p>Each test tries to break the registry's code validation rather than confirm it: malformed
 * ids, wrong prefixes, out-of-range numbers and null inputs must all be rejected without throwing
 * on the lookup path, and tier ceilings must hold for every enumerated entity.
 */
class CodedEntityRegistryFalsificationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void malformedCodedIdsAreRejectedWithoutException() {
        String[] malformed = {
            "",
            " ",
            "ENT",
            "ENT-",
            "ENT-1",
            "ENT-0001",
            "ent-042",
            "ENT-042 ",
            " ENT-042",
            "ENT-abc",
            "ENT-999",
            "ENT-000",
            "ENT-087",
            "XYZ-042",
            "ENT-042-extra"
        };
        for (String candidate : malformed) {
            assertFalse(registry.resolve(candidate).isFound(),
                    "must reject malformed coded id: '" + candidate + "'");
        }
        assertFalse(registry.resolve(null).isFound());
    }

    @Test
    void everyEnumeratedEntityRespectsItsTierCeiling() {
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            assertTrue(entity.baseWeight() <= entity.weightCeiling(),
                    entityId + " base weight exceeds ceiling");
            assertTrue(entity.baseWeight() > 0.0, entityId + " base weight must be positive");
            switch (entity.tier()) {
                case T1 -> assertTrue(entity.weightCeiling() <= 1.5,
                        entityId + " T1 ceiling must never exceed 1.5");
                case T2 -> assertTrue(entity.weightCeiling() <= 4.0,
                        entityId + " T2 ceiling must never exceed 4.0");
                case T3 -> assertTrue(entity.weightCeiling() <= 8.0,
                        entityId + " T3 ceiling must never exceed 8.0");
                default -> throw new AssertionError("unexpected tier for " + entityId);
            }
        }
    }

    @Test
    void resolutionOfUnknownIdCarriesNoEntity() {
        EntityResolution resolution = registry.resolve("ENT-999");
        assertFalse(resolution.isFound());
        assertTrue(resolution.entity().isEmpty());
    }

    @Test
    void entityIdsAreImmutableAgainstCallerMutation() {
        var ids = registry.entityIds();
        assertThrows(UnsupportedOperationException.class, () -> ids.add("ENT-999"));
        assertEquals(86, registry.entityIds().size());
    }
}
