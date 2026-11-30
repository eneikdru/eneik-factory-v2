package com.eneik.factory.weights;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Integration-style ranking test for {@link WeightReadModelService}.
 *
 * <p>Seeds a repository with mixed tiers and asserts that the ranking path
 * returns entities ordered by their effective weight, and that the read model
 * is the single source of truth: the weights it returns are exactly the
 * weights the repository supplied, so no consumer recomputed a weight
 * independently.</p>
 */
class WeightReadModelRankingTest {

    private static final double TOLERANCE = 1e-12d;

    /** In-memory repository that records exactly what it was asked for. */
    private static final class RecordingRepository implements WeightedEntityRepository {

        private final List<WeightedEntity> entities;
        private final List<Tier> queriedTiers = new ArrayList<>();

        RecordingRepository(List<WeightedEntity> entities) {
            this.entities = entities;
        }

        @Override
        public List<WeightedEntity> findByTier(Tier tier) {
            queriedTiers.add(tier);
            List<WeightedEntity> result = new ArrayList<>();
            for (WeightedEntity entity : entities) {
                if (entity.tier() == tier) {
                    result.add(entity);
                }
            }
            return result;
        }
    }

    private static WeightedEntity entity(String id, Tier tier, double effectiveWeight) {
        return new WeightedEntity(id, tier, effectiveWeight);
    }

    @Test
    @DisplayName("Ranking returns entities ordered by effective weight descending")
    void rankingFollowsEffectiveWeights() {
        List<WeightedEntity> seeded = List.of(
                entity("ENT-001", Tier.T1, 1.0d),
                entity("ENT-002", Tier.T1, 1.5d),
                entity("ENT-003", Tier.T1, 0.5d),
                entity("ENT-031", Tier.T2, 2.5d),
                entity("ENT-032", Tier.T2, 4.0d),
                entity("ENT-061", Tier.T3, 5.0d),
                entity("ENT-062", Tier.T3, 8.0d));
        RecordingRepository repository = new RecordingRepository(seeded);
        WeightReadModelService service = new WeightReadModelService(repository);

        TierWeightView t1 = service.viewForTier(Tier.T1);
        List<WeightedEntity> t1Entities = t1.entities();
        assertEquals(3, t1Entities.size());
        assertEquals("ENT-002", t1Entities.get(0).entityId());
        assertEquals("ENT-001", t1Entities.get(1).entityId());
        assertEquals("ENT-003", t1Entities.get(2).entityId());

        TierWeightView t3 = service.viewForTier(Tier.T3);
        List<WeightedEntity> t3Entities = t3.entities();
        assertEquals("ENT-062", t3Entities.get(0).entityId());
        assertEquals("ENT-061", t3Entities.get(1).entityId());
    }

    @Test
    @DisplayName("Returned weights are exactly the repository weights (no recomputation)")
    void readModelDoesNotRecomputeWeights() {
        List<WeightedEntity> seeded = List.of(
                entity("ENT-001", Tier.T1, 1.25d),
                entity("ENT-031", Tier.T2, 3.75d),
                entity("ENT-061", Tier.T3, 7.5d));
        RecordingRepository repository = new RecordingRepository(seeded);
        WeightReadModelService service = new WeightReadModelService(repository);

        Map<Tier, TierWeightView> all = service.viewForAllTiers();
        assertEquals(1.25d, all.get(Tier.T1).entities().get(0).effectiveWeight(), TOLERANCE);
        assertEquals(3.75d, all.get(Tier.T2).entities().get(0).effectiveWeight(), TOLERANCE);
        assertEquals(7.5d, all.get(Tier.T3).entities().get(0).effectiveWeight(), TOLERANCE);
    }

    @Test
    @DisplayName("Tier order T3 > T2 > T1 holds across the mixed-tier ranking")
    void tierOrderHoldsAcrossRanking() {
        List<WeightedEntity> seeded = List.of(
                entity("ENT-001", Tier.T1, 1.5d),
                entity("ENT-031", Tier.T2, 4.0d),
                entity("ENT-061", Tier.T3, 8.0d));
        WeightReadModelService service = new WeightReadModelService(
                new RecordingRepository(seeded));

        double t1Max = service.viewForTier(Tier.T1).entities().get(0).effectiveWeight();
        double t2Max = service.viewForTier(Tier.T2).entities().get(0).effectiveWeight();
        double t3Max = service.viewForTier(Tier.T3).entities().get(0).effectiveWeight();
        assertTrue(t3Max > t2Max, () -> "T3 (" + t3Max + ") must exceed T2 (" + t2Max + ")");
        assertTrue(t2Max > t1Max, () -> "T2 (" + t2Max + ") must exceed T1 (" + t1Max + ")");
    }

    @Test
    @DisplayName("Empty tier yields an empty view, not an error")
    void emptyTierYieldsEmptyView() {
        WeightReadModelService service = new WeightReadModelService(
                new RecordingRepository(List.of()));
        TierWeightView view = service.viewForTier(Tier.T2);
        assertEquals(Tier.T2, view.tier());
        assertTrue(view.entities().isEmpty());
    }
}
