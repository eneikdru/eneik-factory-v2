package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry's code validation.
 *
 * <p>Popper D008: prove the registry rejects malformed and unknown codes rather
 * than silently resolving them. Each test supplies an input that must fail and
 * asserts the typed not-found / rejection outcome.
 */
class CodedEntityRegistryFalsificationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void malformedCodesAreRejectedWithoutException() {
        for (String bad : new String[] {"", " ", "ENT", "ENT-", "ENT-1", "ENT-0001", "ent-042", "ENT-042 ", " ENT-042", "ENT_042", "ENT-999", "ENT-087", "ENT-000"}) {
            EntityResolution resolution = registry.resolve(bad);
            assertFalse(resolution.isFound(), "malformed code must not resolve: <" + bad + ">");
            assertTrue(resolution.entity().isEmpty(), "malformed code must yield no entity: <" + bad + ">");
        }
    }

    @Test
    void nullCodeIsRejectedWithoutException() {
        EntityResolution resolution = registry.resolve(null);
        assertFalse(resolution.isFound());
        assertTrue(resolution.entity().isEmpty());
    }

    @Test
    void everyEnumeratedIdResolvesToItself() {
        Set<String> ids = registry.entityIds();
        assertEquals(86, ids.size(), "registry must enumerate exactly 86 entities");
        for (String id : ids) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "enumerated id must resolve: " + id);
            assertEquals(id, resolution.entity().orElseThrow().entityId());
        }
    }

    @Test
    void tierCeilingsAreMonotonicT3OverT2OverT1() {
        double t3Ceiling = 0.0d;
        double t2Ceiling = 0.0d;
        double t1Ceiling = 0.0d;
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            switch (entity.tier()) {
                case T3 -> t3Ceiling = Math.max(t3Ceiling, entity.weightCeiling());
                case T2 -> t2Ceiling = Math.max(t2Ceiling, entity.weightCeiling());
                case T1 -> t1Ceiling = Math.max(t1Ceiling, entity.weightCeiling());
            }
        }
        assertTrue(t3Ceiling > t2Ceiling, "T3 ceiling must exceed T2 ceiling");
        assertTrue(t2Ceiling > t1Ceiling, "T2 ceiling must exceed T1 ceiling");
        assertTrue(t1Ceiling <= 1.5d, "T1 hard ceiling must never exceed 1.5");
    }

    @Test
    void baseWeightNeverExceedsCeilingForAnyEntity() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            assertTrue(
                    entity.baseWeight() <= entity.weightCeiling(),
                    "base weight must not exceed ceiling for " + id);
        }
    }
}
