package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry.
 *
 * <p>These tests deliberately try to break the registry's invariants rather
 * than confirm the happy path: they assert that no tier can exceed its hard
 * ceiling under any runtime multiplier, that malformed coded ids never resolve,
 * and that the registry exposes no plaintext name field.</p>
 */
class CodedEntityRegistryFalsificationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void t1NeverExceedsHardCeilingUnderAnyMultiplier() {
        // Falsification: sweep a wide range of multipliers, including absurd ones.
        double[] multipliers = {0.0, 0.5, 1.0, 1.5, 2.0, 10.0, 1000.0, Double.MAX_VALUE};
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() != Tier.T1) {
                continue;
            }
            for (double multiplier : multipliers) {
                double effective = Math.min(entity.weightCeiling(), entity.baseWeight() * multiplier);
                assertTrue(
                        effective <= 1.5,
                        "T1 entity " + id + " exceeded hard ceiling 1.5 at multiplier " + multiplier
                                + " (effective=" + effective + ")");
            }
        }
    }

    @Test
    void everyTierCeilingIsAtLeastItsBaseWeight() {
        for (Tier tier : Tier.values()) {
            assertTrue(
                    tier.weightCeiling() >= tier.baseWeight(),
                    "Tier " + tier + " has ceiling below base weight");
        }
    }

    @Test
    void tierOrderingIsStrictlyT3OverT2OverT1() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
        assertTrue(Tier.T3.weightCeiling() > Tier.T2.weightCeiling());
        assertTrue(Tier.T2.weightCeiling() > Tier.T1.weightCeiling());
    }

    @Test
    void malformedCodedIdsNeverResolve() {
        String[] malformed = {
            "",
            "ENT-",
            "ENT-1",
            "ENT-0001",
            "ENT-087",
            "ENT-999",
            "ent-042",
            " ENT-042",
            "ENT-042 ",
            "ENT-04X",
            "not-a-coded-id",
            null
        };
        for (String candidate : malformed) {
            assertFalse(
                    registry.resolve(candidate).isFound(),
                    "Malformed id resolved unexpectedly: " + candidate);
        }
    }

    @Test
    void registryExposesNoPlaintextNameField() {
        // Falsification: reflectively assert CodedEntity has no name-like field.
        for (java.lang.reflect.Field field : CodedEntity.class.getDeclaredFields()) {
            String name = field.getName().toLowerCase(java.util.Locale.ROOT);
            assertFalse(
                    name.contains("name") || name.contains("label") || name.contains("title"),
                    "CodedEntity exposes a plaintext name-like field: " + field.getName());
        }
    }

    @Test
    void entityCountMatchesDeclaredConstant() {
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, registry.entityIds().size());
    }
}
