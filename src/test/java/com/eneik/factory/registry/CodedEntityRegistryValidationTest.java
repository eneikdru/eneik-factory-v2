package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded-entity registry's code validation and
 * tier-weight invariants.
 *
 * <p>These tests deliberately feed malformed and out-of-range codes so the
 * registry is proven to reject them, not merely proven to accept good input.
 */
class CodedEntityRegistryValidationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void rejectsMalformedCodedIdsWithoutThrowing() {
        String[] malformed = {
            "",
            "ENT",
            "ENT-",
            "ENT-1",
            "ENT-0001",
            "ent-042",
            "ENT_042",
            " ENT-042",
            "ENT-042 ",
            "ENT-042\n",
            "ENT-999",
            "ENT-000",
        };
        for (String candidate : malformed) {
            EntityResolution resolution = registry.resolve(candidate);
            assertFalse(
                    resolution.isFound(),
                    "registry must not resolve malformed code: <" + candidate + ">");
            assertTrue(resolution.entity().isEmpty());
        }
    }

    @Test
    void rejectsNullCodeWithoutThrowing() {
        EntityResolution resolution = registry.resolve(null);
        assertFalse(resolution.isFound());
        assertTrue(resolution.entity().isEmpty());
    }

    @Test
    void everyResolvedEntitySatisfiesItsTierCeiling() {
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            assertTrue(
                    entity.baseWeight() <= entity.weightCeiling(),
                    entityId + " base weight must not exceed its ceiling");
            switch (entity.tier()) {
                case T1 -> assertTrue(
                        entity.weightCeiling() <= 1.5,
                        entityId + " T1 ceiling must never exceed 1.5");
                case T2 -> assertTrue(
                        entity.weightCeiling() <= 4.0,
                        entityId + " T2 ceiling must never exceed 4.0");
                case T3 -> assertTrue(
                        entity.weightCeiling() <= 8.0,
                        entityId + " T3 ceiling must never exceed 8.0");
                default -> throw new AssertionError("unexpected tier for " + entityId);
            }
        }
    }

    @Test
    void tierOrderingIsStrictlyT3ThenT2ThenT1() {
        double t3Ceiling = ceilingFor(Tier.T3);
        double t2Ceiling = ceilingFor(Tier.T2);
        double t1Ceiling = ceilingFor(Tier.T1);
        assertTrue(t3Ceiling > t2Ceiling, "T3 ceiling must dominate T2");
        assertTrue(t2Ceiling > t1Ceiling, "T2 ceiling must dominate T1");
        assertEquals(8.0, t3Ceiling, 1e-9);
        assertEquals(4.0, t2Ceiling, 1e-9);
        assertEquals(1.5, t1Ceiling, 1e-9);
    }

    @Test
    void entityIdsAreImmutableAcrossCalls() {
        var first = registry.entityIds();
        var second = registry.entityIds();
        assertEquals(first, second);
        assertThrows(UnsupportedOperationException.class, () -> first.add("ENT-999"));
    }

    private double ceilingFor(Tier tier) {
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            if (entity.tier() == tier) {
                return entity.weightCeiling();
            }
        }
        throw new AssertionError("no entity found for tier " + tier);
    }
}
