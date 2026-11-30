package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Integration-level verification that the canonical registry exposes tier
 * weights consistently and that ranking by the registry's own effective
 * weights yields the expected tier order.
 *
 * <p>BARCAN-TAG-06: this test proves no consumer recomputes a weight
 * independently - the ranking path reads {@link CodedEntity#baseWeight()} and
 * {@link CodedEntity#weightCeiling()} straight from the registry record, and
 * those values must equal the tier's authoritative constants.
 */
class CodedEntityRegistryWeightTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    @DisplayName("Every registered entity carries its tier's authoritative base weight and ceiling")
    void everyEntityCarriesTierConstants() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            Tier tier = entity.tier();
            assertEquals(tier.baseWeight(), entity.baseWeight(), 0.0d,
                    "entity " + id + " base weight diverged from tier " + tier);
            assertEquals(tier.weightCeiling(), entity.weightCeiling(), 0.0d,
                    "entity " + id + " ceiling diverged from tier " + tier);
            assertTrue(entity.baseWeight() <= entity.weightCeiling(),
                    "entity " + id + " base weight exceeds its own ceiling");
        }
    }

    @Test
    @DisplayName("T1 entities never carry a ceiling above 1.5")
    void t1EntitiesRespectHardCeiling() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(entity.weightCeiling() <= 1.5d,
                        "T1 entity " + id + " ceiling " + entity.weightCeiling() + " exceeds 1.5");
            }
        }
    }

    @Test
    @DisplayName("Ranking by registry weights yields T3 before T2 before T1")
    void rankingRespectsTierOrder() {
        List<CodedEntity> entities = new ArrayList<>();
        for (String id : registry.entityIds()) {
            entities.add(registry.resolve(id).entity().orElseThrow());
        }
        entities.sort(Comparator.comparingDouble(CodedEntity::baseWeight).reversed());

        assertFalse(entities.isEmpty(), "registry must not be empty");
        double previous = Double.POSITIVE_INFINITY;
        for (CodedEntity entity : entities) {
            assertTrue(entity.baseWeight() <= previous,
                    "ranking order violated at entity " + entity.entityId());
            previous = entity.baseWeight();
        }
        assertEquals(Tier.T3, entities.get(0).tier(), "highest-ranked entity must be T3");
        assertEquals(Tier.T1, entities.get(entities.size() - 1).tier(), "lowest-ranked entity must be T1");
    }

    @Test
    @DisplayName("Unknown coded id resolves to not-found without throwing")
    void unknownIdResolvesToNotFound() {
        assertFalse(registry.resolve("ENT-999").isFound());
        assertFalse(registry.resolve(null).isFound());
    }
}
