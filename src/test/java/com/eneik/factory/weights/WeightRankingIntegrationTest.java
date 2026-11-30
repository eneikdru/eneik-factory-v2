package com.eneik.factory.weights;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * Integration test for the ranking path: seeds the registry with mixed tiers
 * and proves the read model returns entities ordered by effective weight, with
 * no consumer recomputing a weight independently.
 *
 * <p>The repository is a fixed in-memory seed; the service under test is the
 * real {@link WeightReadModelService}. Effective weights are supplied by the
 * seed (as the persistence layer would), so the test proves the ordering
 * contract rather than re-deriving the weight formula.
 */
class WeightRankingIntegrationTest {

    private static final double EPSILON = 1e-9d;

    private static final class SeededRepository implements WeightedEntityRepository {

        private final Map<Tier, List<WeightedEntity>> byTier = new EnumMap<>(Tier.class);

        SeededRepository(List<WeightedEntity> entities) {
            for (Tier tier : Tier.values()) {
                byTier.put(tier, new ArrayList<>());
            }
            for (WeightedEntity entity : entities) {
                byTier.get(entity.tier()).add(entity);
            }
        }

        @Override
        public List<WeightedEntity> findByTier(Tier tier) {
            return new ArrayList<>(byTier.get(tier));
        }
    }

    @Test
    void mixedTierSeedRanksByEffectiveWeightDescendingWithinEachTier() {
        List<WeightedEntity> seed = List.of(
                new WeightedEntity("ENT-T1-LOW", Tier.T1, 1.0d),
                new WeightedEntity("ENT-T1-HIGH", Tier.T1, 1.5d),
                new WeightedEntity("ENT-T2-LOW", Tier.T2, 2.5d),
                new WeightedEntity("ENT-T2-HIGH", Tier.T2, 4.0d),
                new WeightedEntity("ENT-T3-LOW", Tier.T3, 5.0d),
                new WeightedEntity("ENT-T3-HIGH", Tier.T3, 8.0d));

        WeightReadModelService service = new WeightReadModelService(new SeededRepository(seed));
        Map<Tier, TierWeightView> all = service.viewForAllTiers();

        assertEquals(List.of("ENT-T1-HIGH", "ENT-T1-LOW"), ids(all.get(Tier.T1)));
        assertEquals(List.of("ENT-T2-HIGH", "ENT-T2-LOW"), ids(all.get(Tier.T2)));
        assertEquals(List.of("ENT-T3-HIGH", "ENT-T3-LOW"), ids(all.get(Tier.T3)));
    }

    @Test
    void returnedEffectiveWeightsMatchTheSeededValuesExactly() {
        List<WeightedEntity> seed = List.of(
                new WeightedEntity("ENT-T1", Tier.T1, 1.5d),
                new WeightedEntity("ENT-T2", Tier.T2, 4.0d),
                new WeightedEntity("ENT-T3", Tier.T3, 8.0d));

        WeightReadModelService service = new WeightReadModelService(new SeededRepository(seed));
        Map<Tier, TierWeightView> all = service.viewForAllTiers();

        assertEquals(1.5d, all.get(Tier.T1).entities().get(0).effectiveWeight(), EPSILON);
        assertEquals(4.0d, all.get(Tier.T2).entities().get(0).effectiveWeight(), EPSILON);
        assertEquals(8.0d, all.get(Tier.T3).entities().get(0).effectiveWeight(), EPSILON);
    }

    @Test
    void noReturnedWeightExceedsItsTierCeiling() {
        List<WeightedEntity> seed = List.of(
                new WeightedEntity("ENT-T1", Tier.T1, 1.5d),
                new WeightedEntity("ENT-T2", Tier.T2, 4.0d),
                new WeightedEntity("ENT-T3", Tier.T3, 8.0d));

        WeightReadModelService service = new WeightReadModelService(new SeededRepository(seed));
        Map<Tier, TierWeightView> all = service.viewForAllTiers();

        for (Tier tier : Tier.values()) {
            for (WeightedEntity entity : all.get(tier).entities()) {
                assertTrue(entity.effectiveWeight() <= tier.ceiling() + EPSILON,
                        entity.entityId() + " exceeded ceiling for " + tier);
            }
        }
    }

    @Test
    void tierOrderingHoldsAcrossTheWholeReadModel() {
        List<WeightedEntity> seed = List.of(
                new WeightedEntity("ENT-T1", Tier.T1, 1.5d),
                new WeightedEntity("ENT-T2", Tier.T2, 4.0d),
                new WeightedEntity("ENT-T3", Tier.T3, 8.0d));

        WeightReadModelService service = new WeightReadModelService(new SeededRepository(seed));
        Map<Tier, TierWeightView> all = service.viewForAllTiers();

        double t1 = all.get(Tier.T1).entities().get(0).effectiveWeight();
        double t2 = all.get(Tier.T2).entities().get(0).effectiveWeight();
        double t3 = all.get(Tier.T3).entities().get(0).effectiveWeight();
        assertTrue(t1 <= t2 + EPSILON, "T1 must not outrank T2");
        assertTrue(t2 <= t3 + EPSILON, "T2 must not outrank T3");
    }

    private static List<String> ids(TierWeightView view) {
        List<String> ids = new ArrayList<>();
        for (WeightedEntity entity : view.entities()) {
            ids.add(entity.entityId());
        }
        return ids;
    }
}
