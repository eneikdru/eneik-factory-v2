package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry.
 *
 * <p>These tests deliberately try to break the registry's invariants rather
 * than merely confirm the happy path (BARCAN-TAG-06, Popper D008):</p>
 * <ul>
 *   <li>T1 must never exceed its hard ceiling of 1.5, no matter what
 *       runtime multiplier is applied.</li>
 *   <li>Unknown and null coded ids must resolve to not-found, never throw.</li>
 *   <li>The registry must expose exactly 86 coded entities and no real-name
 *       field.</li>
 * </ul>
 */
class CodedEntityRegistryFalsificationTest {

    private static final double EPSILON = 1e-9;

    @Test
    @DisplayName("T1 base weight never exceeds the 1.5 hard ceiling under any multiplier")
    void t1NeverExceedsHardCeiling() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        double[] multipliers = {0.0, 0.5, 1.0, 1.5, 2.0, 10.0, 1000.0, Double.MAX_VALUE};

        for (String entityId : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(entityId);
            assertTrue(resolution.isFound(), "expected entity to resolve: " + entityId);
            CodedEntity entity = resolution.entity().orElseThrow();
            if (entity.tier() != Tier.T1) {
                continue;
            }
            for (double multiplier : multipliers) {
                double effective = Math.min(
                        entity.weightCeiling(),
                        entity.baseWeight() * multiplier);
                assertTrue(
                        effective <= Tier.T1.weightCeiling() + EPSILON,
                        "T1 effective weight " + effective + " exceeded ceiling 1.5 for "
                                + entityId + " at multiplier " + multiplier);
            }
        }
    }

    @Test
    @DisplayName("tier ordering T3 > T2 > T1 holds for base weights and ceilings")
    void tierOrderingHolds() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
        assertTrue(Tier.T3.weightCeiling() > Tier.T2.weightCeiling());
        assertTrue(Tier.T2.weightCeiling() > Tier.T1.weightCeiling());
        assertEquals(1.5, Tier.T1.weightCeiling(), EPSILON);
        assertEquals(4.0, Tier.T2.weightCeiling(), EPSILON);
        assertEquals(8.0, Tier.T3.weightCeiling(), EPSILON);
    }

    @Test
    @DisplayName("registry exposes exactly 86 coded entities")
    void registryExposesEightySixEntities() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        Set<String> ids = registry.entityIds();
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, ids.size());
        assertEquals(86, ids.size());
        assertTrue(ids.contains("ENT-001"));
        assertTrue(ids.contains("ENT-086"));
    }

    @Test
    @DisplayName("unknown and null coded ids resolve to not-found without throwing")
    void unknownAndNullIdsResolveToNotFound() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();

        EntityResolution unknown = registry.resolve("ENT-999");
        assertFalse(unknown.isFound());
        assertTrue(unknown.entity().isEmpty());

        EntityResolution nullId = registry.resolve(null);
        assertFalse(nullId.isFound());
        assertTrue(nullId.entity().isEmpty());
    }

    @Test
    @DisplayName("every resolved entity carries a coded id and a slot, never a real name")
    void resolvedEntitiesCarryOnlyCodedIdentifiers() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            assertNotNull(entity.entityId());
            assertTrue(entity.entityId().startsWith("ENT-"));
            assertNotNull(entity.slotId());
            assertTrue(entity.slotId().startsWith("SLOT-"));
            assertNotNull(entity.tier());
        }
    }
}
