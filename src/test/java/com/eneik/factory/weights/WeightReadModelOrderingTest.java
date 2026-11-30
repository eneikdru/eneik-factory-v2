package com.eneik.factory.weights;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * Falsification suite for the operator weight read model.
 *
 * <p>Attacks the ordering contract with mixed tiers and ties, and proves the
 * read model never recomputes a weight independently of the stored value.
 * Only {@link com.eneik.factory.weights.Tier} is used here: the sibling
 * {@code com.eneik.factory.weight.Tier} is a different type and must not leak
 * into this package's tests.</p>
 */
class WeightReadModelOrderingTest {

    private static WeightedEntity entity(String id, Tier tier, double effectiveWeight) {
        return new WeightedEntity(id, tier, effectiveWeight);
    }

    private static WeightedEntityRepository repositoryOf(List<WeightedEntity> entities) {
        return new WeightedEntityRepository() {
            @Override
            public List<WeightedEntity> findByTier(Tier tier) {
                return entities.stream()
                        .filter(e -> e.tier() == tier)
                        .toList();
            }
        };
    }

    @Test
    void ordersEntitiesByEffectiveWeightDescendingWithinTier() {
        WeightedEntityRepository repository = repositoryOf(List.of(
                entity("t1-low", Tier.T1, 1.0d),
                entity("t1-high", Tier.T1, 1.5d),
                entity("t1-mid", Tier.T1, 1.25d)));

        TierWeightView view = new WeightReadModelService(repository).viewForTier(Tier.T1);

        assertEquals(List.of("t1-high", "t1-mid", "t1-low"),
                view.entities().stream().map(WeightedEntity::entityId).toList());
    }

    @Test
    void breaksTiesByEntityIdSoOrderingIsTotal() {
        WeightedEntityRepository repository = repositoryOf(List.of(
                entity("b", Tier.T2, 2.5d),
                entity("a", Tier.T2, 2.5d),
                entity("c", Tier.T2, 2.5d)));

        TierWeightView view = new WeightReadModelService(repository).viewForTier(Tier.T2);

        assertEquals(List.of("a", "b", "c"),
                view.entities().stream().map(WeightedEntity::entityId).toList());
    }

    @Test
    void returnsStoredWeightsWithoutRecomputingThem() {
        // Deliberately inconsistent with any base*multiplier formula: if the read
        // model recomputed, these values would change and the assertion would fail.
        WeightedEntityRepository repository = repositoryOf(List.of(
                entity("t3", Tier.T3, 7.75d),
                entity("t1", Tier.T1, 1.5d)));

        WeightReadModelService service = new WeightReadModelService(repository);

        assertEquals(7.75d, service.viewForTier(Tier.T3).entities().get(0).effectiveWeight());
        assertEquals(1.5d, service.viewForTier(Tier.T1).entities().get(0).effectiveWeight());
    }

    @Test
    void emptyTierYieldsEmptyViewWithTierEchoed() {
        WeightReadModelService service = new WeightReadModelService(repositoryOf(List.of()));

        TierWeightView view = service.viewForTier(Tier.T2);

        assertEquals(Tier.T2, view.tier());
        assertTrue(view.entities().isEmpty());
    }

    @Test
    void unknownTierNameRaisesTypedError() {
        WeightReadModelService service = new WeightReadModelService(repositoryOf(List.of()));

        assertThrows(UnknownTierException.class, () -> service.viewForTier("T9"));
    }

    @Test
    void allTiersViewContainsEveryTierIncludingEmptyOnes() {
        WeightedEntityRepository repository = repositoryOf(List.of(
                entity("t1", Tier.T1, 1.5d)));

        Map<Tier, TierWeightView> all = new WeightReadModelService(repository).viewForAllTiers();

        assertEquals(Tier.values().length, all.size());
        for (Tier tier : Tier.values()) {
            assertTrue(all.containsKey(tier), "missing tier " + tier);
        }
        assertEquals(1, all.get(Tier.T1).entities().size());
        assertTrue(all.get(Tier.T3).entities().isEmpty());
    }
}
