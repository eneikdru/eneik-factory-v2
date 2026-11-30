package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry.
 *
 * <p>These tests deliberately try to break the registry's invariants: an
 * unknown code must not resolve, a null code must not throw, and every one of
 * the 86 coded entities must resolve to a record whose tier ceiling is the
 * authoritative one. A registry that silently returns a default record for an
 * unknown code would pass a naive "lookup works" test but fails here.</p>
 */
class CodedEntityRegistryTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void resolvesEveryCodedEntityExactlyOnce() {
        Set<String> ids = registry.entityIds();
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, ids.size(),
                "registry must expose exactly 86 coded entities");
        for (String id : ids) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "coded id must resolve: " + id);
            assertEquals(id, resolution.entity().orElseThrow().entityId());
        }
    }

    @Test
    void unknownCodeDoesNotResolve() {
        assertFalse(registry.resolve("ENT-999").isFound(),
                "an out-of-range coded id must not resolve");
        assertFalse(registry.resolve("not-a-code").isFound(),
                "a non-coded string must not resolve");
        assertFalse(registry.resolve("").isFound(),
                "an empty string must not resolve");
    }

    @Test
    void nullCodeDoesNotThrowAndDoesNotResolve() {
        EntityResolution resolution = registry.resolve(null);
        assertNotNull(resolution);
        assertFalse(resolution.isFound(), "null must yield not-found, never a record");
    }

    @Test
    void everyEntityCarriesItsTierCeiling() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            assertEquals(entity.tier().baseWeight(), entity.baseWeight(), 0.0d,
                    "base weight must come from the tier: " + id);
            assertEquals(entity.tier().weightCeiling(), entity.weightCeiling(), 0.0d,
                    "ceiling must come from the tier: " + id);
        }
    }

    @Test
    void tierCeilingsMatchTheOntologyContract() {
        assertEquals(1.5d, Tier.T1.weightCeiling(), 0.0d, "T1 hard ceiling is 1.5");
        assertEquals(4.0d, Tier.T2.weightCeiling(), 0.0d, "T2 ceiling is 4.0");
        assertEquals(8.0d, Tier.T3.weightCeiling(), 0.0d, "T3 ceiling is 8.0");
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight(), "T3 must outrank T2");
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight(), "T2 must outrank T1");
    }
}
