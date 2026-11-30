package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification suite for {@link CodedEntityRegistry} code validation.
 *
 * <p>Popper D008: rather than only proving the registry resolves a known good
 * code, these tests actively try to break it with malformed, out-of-range and
 * boundary codes and assert the registry refuses them without throwing on the
 * lookup path.
 */
class CodedEntityRegistryFalsificationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void malformedCodesAreRejectedWithoutException() {
        String[] malformed = {
            "",
            " ",
            "ENT",
            "ENT-",
            "ENT-1",
            "ENT-01",
            "ENT-0001",
            "ent-042",
            "ENT_042",
            "ENT-042 ",
            " ENT-042",
            "ENT-04X",
            "ENT--42",
            "ENT-999",
            "ENT-000",
            "ENT-087",
            "ENT-1000",
            "not-a-coded-id",
            "\u0000ENT-042"
        };
        for (String code : malformed) {
            EntityResolution resolution = registry.resolve(code);
            assertFalse(resolution.isFound(), "registry must not resolve malformed code: <" + code + ">");
            assertTrue(resolution.entity().isEmpty(), "malformed code must yield no entity: <" + code + ">");
        }
    }

    @Test
    void nullCodeIsRejectedWithoutException() {
        EntityResolution resolution = registry.resolve(null);
        assertFalse(resolution.isFound());
        assertTrue(resolution.entity().isEmpty());
    }

    @Test
    void boundaryCodesEnt001AndEnt086AreAccepted() {
        assertTrue(registry.resolve("ENT-001").isFound(), "ENT-001 is the lower boundary and must resolve");
        assertTrue(registry.resolve("ENT-086").isFound(), "ENT-086 is the upper boundary and must resolve");
    }

    @Test
    void everyEnumeratedCodeResolvesToItself() {
        Set<String> ids = registry.entityIds();
        assertEquals(86, ids.size(), "registry must enumerate exactly 86 entities");
        for (String id : ids) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "enumerated code must resolve: " + id);
            assertEquals(id, resolution.entity().orElseThrow().entityId());
        }
    }

    @Test
    void everyEntityRespectsItsTierCeiling() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            assertTrue(entity.baseWeight() <= entity.weightCeiling(),
                    "base weight must not exceed ceiling for " + id);
            assertTrue(entity.baseWeight() > 0.0d, "base weight must be positive for " + id);
            assertTrue(entity.weightCeiling() > 0.0d, "ceiling must be positive for " + id);
        }
    }

    @Test
    void t1EntitiesNeverExceedHardCeilingOfOnePointFive() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(entity.weightCeiling() <= 1.5d,
                        "T1 ceiling must never exceed 1.5 for " + id + " but was " + entity.weightCeiling());
            }
        }
    }

    @Test
    void entityIdsViewIsImmutable() {
        Set<String> ids = registry.entityIds();
        assertThrows(UnsupportedOperationException.class, () -> ids.add("ENT-999"));
    }
}
