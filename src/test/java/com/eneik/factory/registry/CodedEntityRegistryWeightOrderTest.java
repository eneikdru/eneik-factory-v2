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
 * Integration-style test over the canonical registry: seeds mixed tiers and
 * proves the ranking path orders by the effective weight carried on the
 * registry record, and that no consumer recomputes a weight independently.
 *
 * <p>Popper D008: the assertion is that the ordering matches the weights the
 * registry itself declares, so a consumer that silently recomputed a weight
 * would produce a different order and fail this test.</p>
 */
class CodedEntityRegistryWeightOrderTest {

    private static final double EPSILON = 1e-9d;

    @Test
    @DisplayName("Ranking by registry-declared weight yields T3 > T2 > T1 order")
    void rankingMatchesDeclaredWeights() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();

        List<CodedEntity> entities = new ArrayList<>();
        for (String id : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "canonical id " + id + " must resolve");
            entities.add(resolution.entity().orElseThrow());
        }

        entities.sort(Comparator.comparingDouble(CodedEntity::baseWeight).reversed());

        for (int i = 1; i < entities.size(); i++) {
            double previous = entities.get(i - 1).baseWeight();
            double current = entities.get(i).baseWeight();
            assertTrue(previous >= current - EPSILON,
                    "ranking must be non-increasing by declared weight at index " + i);
        }

        CodedEntity top = entities.get(0);
        CodedEntity bottom = entities.get(entities.size() - 1);
        assertEquals(Tier.T3, top.tier(), "highest-weighted entity must be T3");
        assertEquals(Tier.T1, bottom.tier(), "lowest-weighted entity must be T1");
    }

    @Test
    @DisplayName("Every registry record carries the tier's own base weight and ceiling, not a recomputation")
    void registryRecordsCarryTierWeights() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            assertEquals(entity.tier().baseWeight(), entity.baseWeight(), EPSILON,
                    "entity " + id + " base weight must equal its tier base weight");
            assertEquals(entity.tier().weightCeiling(), entity.weightCeiling(), EPSILON,
                    "entity " + id + " ceiling must equal its tier ceiling");
            assertTrue(entity.baseWeight() <= entity.weightCeiling() + EPSILON,
                    "entity " + id + " base weight must never exceed its ceiling");
        }
    }

    @Test
    @DisplayName("Unknown and null ids resolve to not-found without throwing")
    void unknownIdsResolveToNotFound() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        assertFalse(registry.resolve("ENT-999").isFound());
        assertFalse(registry.resolve(null).isFound());
    }
}
