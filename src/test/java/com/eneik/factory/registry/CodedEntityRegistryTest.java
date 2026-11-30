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
 * <p>Each test attempts to break an invariant rather than merely confirm a
 * happy path: the T1 hard ceiling must hold for every entity, resolution must
 * be deterministic and total over the coded id space, and unknown or null ids
 * must never resolve to a record.</p>
 */
class CodedEntityRegistryTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void registryExposesExactlyTheDeclaredEntityCount() {
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, registry.entityIds().size());
    }

    @Test
    void everyCodedIdResolvesToItself() {
        for (String id : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "expected " + id + " to resolve");
            assertEquals(id, resolution.entity().orElseThrow().entityId());
        }
    }

    @Test
    void t1NeverExceedsItsHardCeiling() {
        double ceiling = Tier.T1.weightCeiling();
        assertEquals(1.5, ceiling, 1e-9, "T1 hard ceiling must be 1.5");
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(entity.baseWeight() <= ceiling,
                        id + " base weight " + entity.baseWeight() + " exceeds T1 ceiling " + ceiling);
                assertTrue(entity.weightCeiling() <= ceiling,
                        id + " declared ceiling " + entity.weightCeiling() + " exceeds T1 ceiling " + ceiling);
            }
        }
    }

    @Test
    void tierOrderingIsStrictlyMonotonic() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
        assertTrue(Tier.T3.weightCeiling() > Tier.T2.weightCeiling());
        assertTrue(Tier.T2.weightCeiling() > Tier.T1.weightCeiling());
    }

    @Test
    void unknownCodedIdDoesNotResolve() {
        EntityResolution resolution = registry.resolve("ENT-999");
        assertFalse(resolution.isFound());
        assertTrue(resolution.entity().isEmpty());
    }

    @Test
    void nullCodedIdDoesNotResolve() {
        EntityResolution resolution = registry.resolve(null);
        assertFalse(resolution.isFound());
        assertTrue(resolution.entity().isEmpty());
    }

    @Test
    void malformedCodedIdsDoNotResolve() {
        for (String malformed : new String[] {"", "ENT-1", "ent-001", "ENT-001 ", " ENT-001", "ENT-0001"}) {
            assertFalse(registry.resolve(malformed).isFound(),
                    "malformed id should not resolve: '" + malformed + "'");
        }
    }

    @Test
    void slotAssignmentIsDeterministicAndBounded() {
        Set<String> ids = registry.entityIds();
        for (String id : ids) {
            CodedEntity first = registry.resolve(id).entity().orElseThrow();
            CodedEntity second = CodedEntityRegistry.canonical().resolve(id).entity().orElseThrow();
            assertEquals(first, second, "resolution must be deterministic for " + id);
            assertNotNull(first.slotId());
            assertTrue(first.slotId().matches("SLOT-0[0-9]|SLOT-1[0-2]"),
                    "slot id out of declared range: " + first.slotId());
        }
    }
}
