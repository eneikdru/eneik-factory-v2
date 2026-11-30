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
 * <p>These tests deliberately try to break the registry's invariants rather
 * than confirm that a happy-path lookup works. Each test names the exact
 * input that would falsify the claim under test.
 */
class CodedEntityRegistryFalsificationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void tierCeilingsAreStrictlyOrderedT3OverT2OverT1() {
        double t3Base = 0.0;
        double t3Ceiling = 0.0;
        double t2Base = 0.0;
        double t2Ceiling = 0.0;
        double t1Base = 0.0;
        double t1Ceiling = 0.0;

        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            switch (entity.tier()) {
                case T3 -> {
                    t3Base = Math.max(t3Base, entity.baseWeight());
                    t3Ceiling = Math.max(t3Ceiling, entity.weightCeiling());
                }
                case T2 -> {
                    t2Base = Math.max(t2Base, entity.baseWeight());
                    t2Ceiling = Math.max(t2Ceiling, entity.weightCeiling());
                }
                case T1 -> {
                    t1Base = Math.max(t1Base, entity.baseWeight());
                    t1Ceiling = Math.max(t1Ceiling, entity.weightCeiling());
                }
                default -> throw new AssertionError("unexpected tier " + entity.tier());
            }
        }

        assertTrue(t3Base > t2Base, "T3 base must exceed T2 base");
        assertTrue(t2Base > t1Base, "T2 base must exceed T1 base");
        assertTrue(t3Ceiling > t2Ceiling, "T3 ceiling must exceed T2 ceiling");
        assertTrue(t2Ceiling > t1Ceiling, "T2 ceiling must exceed T1 ceiling");
    }

    @Test
    void t1NeverExceedsItsHardCeilingOfOnePointFive() {
        boolean sawT1 = false;
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            if (entity.tier() != Tier.T1) {
                continue;
            }
            sawT1 = true;
            assertTrue(
                    entity.weightCeiling() <= 1.5,
                    "T1 entity " + entityId + " declares a ceiling above 1.5");
            assertTrue(
                    entity.baseWeight() <= entity.weightCeiling(),
                    "T1 entity " + entityId + " has base above its own ceiling");
        }
        assertTrue(sawT1, "registry must contain at least one T1 entity to falsify");
    }

    @Test
    void everyEntityHasBaseAtOrBelowItsCeiling() {
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            assertTrue(
                    entity.baseWeight() <= entity.weightCeiling(),
                    entityId + " base " + entity.baseWeight()
                            + " exceeds ceiling " + entity.weightCeiling());
        }
    }

    @Test
    void malformedCodedIdsAreRejectedWithoutThrowing() {
        String[] malformed = {
            "", " ", "ENT-", "ENT-1", "ENT-0001", "ent-042", "ENT_042",
            "ENT-042 ", " ENT-042", "ENT-999", "ENT-087", "ENT-000",
            "ENT-042;DROP TABLE", "\u0000ENT-042", "ENT-042\n"
        };
        for (String candidate : malformed) {
            EntityResolution resolution = registry.resolve(candidate);
            assertNotNull(resolution, "resolve must never return null for " + candidate);
            assertFalse(
                    resolution.isFound(),
                    "malformed id was accepted: " + candidate.replace("\n", "\\n"));
        }
    }

    @Test
    void nullResolutionIsNotFoundNotAnException() {
        EntityResolution resolution = registry.resolve(null);
        assertNotNull(resolution);
        assertFalse(resolution.isFound());
        assertTrue(resolution.entity().isEmpty());
    }

    @Test
    void entityIdsAreImmutableAcrossCalls() {
        Set<String> first = registry.entityIds();
        Set<String> second = registry.entityIds();
        assertEquals(first, second);
        try {
            first.add("ENT-999");
        } catch (UnsupportedOperationException expected) {
            // Immutable view: the registry cannot be mutated through its own
            // enumeration. This is the desired outcome.
        }
        assertFalse(registry.resolve("ENT-999").isFound());
    }
}
