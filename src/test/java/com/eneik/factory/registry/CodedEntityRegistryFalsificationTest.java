package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Falsification suite for {@link CodedEntityRegistry}.
 *
 * <p>Attacks the registry with unknown ids, null ids, and the full id range to
 * prove that (a) every coded entity resolves deterministically, (b) the tier
 * assignment is monotone in the coded index, and (c) no resolved entity can
 * carry a ceiling above its tier's hard limit.
 */
class CodedEntityRegistryFalsificationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    @DisplayName("Every coded id ENT-001..ENT-086 resolves")
    void everyCodedIdResolves() {
        for (int i = 1; i <= CodedEntityRegistry.ENTITY_COUNT; i++) {
            String id = String.format("ENT-%03d", i);
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "Expected " + id + " to resolve");
            CodedEntity entity = resolution.entity().orElseThrow();
            assertEquals(id, entity.entityId());
        }
    }

    @Test
    @DisplayName("Unknown coded id yields not-found, never an exception")
    void unknownIdYieldsNotFound() {
        assertFalse(registry.resolve("ENT-999").isFound());
        assertFalse(registry.resolve("ENT-000").isFound());
        assertFalse(registry.resolve("not-an-entity").isFound());
        assertFalse(registry.resolve("").isFound());
    }

    @Test
    @DisplayName("Null id yields not-found, never a null dereference")
    void nullIdYieldsNotFound() {
        assertFalse(registry.resolve(null).isFound());
    }

    @Test
    @DisplayName("Registry exposes exactly ENTITY_COUNT ids")
    void entityIdCountMatchesConstant() {
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, registry.entityIds().size());
    }

    @Test
    @DisplayName("Tier assignment is monotone: T1 then T2 then T3 by coded index")
    void tierAssignmentIsMonotone() {
        List<Tier> tiers = new ArrayList<>();
        for (int i = 1; i <= CodedEntityRegistry.ENTITY_COUNT; i++) {
            String id = String.format("ENT-%03d", i);
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            tiers.add(entity.tier());
        }
        int firstT2 = tiers.indexOf(Tier.T2);
        int firstT3 = tiers.indexOf(Tier.T3);
        assertTrue(firstT2 > 0, "T2 must appear after T1");
        assertTrue(firstT3 > firstT2, "T3 must appear after T2");
        for (int i = 0; i < firstT2; i++) {
            assertEquals(Tier.T1, tiers.get(i), "Index " + (i + 1) + " must be T1");
        }
        for (int i = firstT2; i < firstT3; i++) {
            assertEquals(Tier.T2, tiers.get(i), "Index " + (i + 1) + " must be T2");
        }
        for (int i = firstT3; i < tiers.size(); i++) {
            assertEquals(Tier.T3, tiers.get(i), "Index " + (i + 1) + " must be T3");
        }
    }

    @Test
    @DisplayName("No resolved entity carries a ceiling above its tier's hard limit")
    void noEntityExceedsTierCeiling() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            double ceiling = entity.weightCeiling();
            switch (entity.tier()) {
                case T1 -> assertTrue(ceiling <= 1.5d, id + " T1 ceiling " + ceiling + " exceeds 1.5");
                case T2 -> assertTrue(ceiling <= 4.0d, id + " T2 ceiling " + ceiling + " exceeds 4.0");
                case T3 -> assertTrue(ceiling <= 8.0d, id + " T3 ceiling " + ceiling + " exceeds 8.0");
                default -> throw new AssertionError("Unexpected tier " + entity.tier());
            }
        }
    }

    @Test
    @DisplayName("Base weight of every entity equals its tier's base weight")
    void baseWeightMatchesTier() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            assertEquals(entity.tier().baseWeight(), entity.baseWeight(), 0.0d,
                    id + " base weight must equal its tier base weight");
        }
    }

    @Test
    @DisplayName("Resolution is deterministic across repeated calls")
    void resolutionIsDeterministic() {
        CodedEntity first = registry.resolve("ENT-042").entity().orElseThrow();
        CodedEntity second = registry.resolve("ENT-042").entity().orElseThrow();
        assertEquals(first, second);
    }
}
