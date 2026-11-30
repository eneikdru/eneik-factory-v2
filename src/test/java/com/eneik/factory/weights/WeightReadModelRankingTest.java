package com.eneik.factory.weights;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Integration-style verification of the ranking path.
 *
 * <p>Seeds a repository with mixed tiers and asserts that the read model
 * returns entities ordered by their stored effective weight, and that the
 * ordering is derived from the stored value rather than recomputed by the
 * consumer. The repository records every tier it was asked for so the test can
 * prove the read model pushes the tier filter down instead of loading all rows.</p>
 */
class WeightReadModelRankingTest {

    /** In-memory repository that records the tiers it was queried for. */
    private static final class RecordingRepository implements WeightedEntityRepository {

        private final Map<Tier, List<WeightedEntity>> byTier = new EnumMap<>(Tier.class);
        private final List<Tier> queriedTiers = new ArrayList<>();

        void seed(Tier tier, WeightedEntity... entities) {
            byTier.put(tier, List.of(entities));
        }

        @Override
        public List<WeightedEntity> findByTier(Tier tier) {
            queriedTiers.add(tier);
            return byTier.getOrDefault(tier, List.of());
        }
    }

    @Test
    @DisplayName("Mixed-tier ranking returns entities ordered by effective weight descending")
    void rankingOrdersByEffectiveWeightDescending() {
        RecordingRepository repository = new RecordingRepository();
        repository.seed(Tier.T1,
                new WeightedEntity("ENT-001", Tier.T1, 1.0d),
                new WeightedEntity("ENT-002", Tier.T1, 1.5d),
                new WeightedEntity("ENT-003", Tier.T1, 0.5d));

        WeightReadModelService service = new WeightReadModelService(repository);
        TierWeightView view = service.viewForTier(Tier.T1);

        List<WeightedEntity> ranked = view.entities();
        assertEquals(3, ranked.size());
        assertEquals("ENT-002", ranked.get(0).entityId());
        assertEquals("ENT-001", ranked.get(1).entityId());
        assertEquals("ENT-003", ranked.get(2).entityId());
    }

    @Test
    @DisplayName("Ranking uses the stored effective weight and never recomputes it")
    void rankingDoesNotRecomputeWeight() {
        RecordingRepository repository = new RecordingRepository();
        // Deliberately store a value that the base*multiplier formula would not
        // produce for T1 (0.9). If the consumer recomputed, the order would flip.
        repository.seed(Tier.T1,
                new WeightedEntity("ENT-010", Tier.T1, 0.9d),
                new WeightedEntity("ENT-011", Tier.T1, 1.2d));

        WeightReadModelService service = new WeightReadModelService(repository);
        List<WeightedEntity> ranked = service.viewForTier(Tier.T1).entities();

        assertEquals("ENT-011", ranked.get(0).entityId());
        assertEquals(1.2d, ranked.get(0).effectiveWeight(), 0.0d);
        assertEquals("ENT-010", ranked.get(1).entityId());
        assertEquals(0.9d, ranked.get(1).effectiveWeight(), 0.0d);
    }

    @Test
    @DisplayName("Ties are broken deterministically by entity id")
    void tiesAreBrokenByEntityId() {
        RecordingRepository repository = new RecordingRepository();
        repository.seed(Tier.T2,
                new WeightedEntity("ENT-020", Tier.T2, 2.5d),
                new WeightedEntity("ENT-019", Tier.T2, 2.5d));

        WeightReadModelService service = new WeightReadModelService(repository);
        List<WeightedEntity> ranked = service.viewForTier(Tier.T2).entities();

        assertEquals("ENT-019", ranked.get(0).entityId());
        assertEquals("ENT-020", ranked.get(1).entityId());
    }

    @Test
    @DisplayName("The read model queries only the requested tier, never all tiers")
    void readModelPushesTierFilterDown() {
        RecordingRepository repository = new RecordingRepository();
        repository.seed(Tier.T3, new WeightedEntity("ENT-061", Tier.T3, 5.0d));

        WeightReadModelService service = new WeightReadModelService(repository);
        service.viewForTier(Tier.T3);

        assertEquals(List.of(Tier.T3), repository.queriedTiers);
    }

    @Test
    @DisplayName("Every tier is present in the all-tiers view, including empty tiers")
    void allTiersViewIncludesEmptyTiers() {
        RecordingRepository repository = new RecordingRepository();
        repository.seed(Tier.T1, new WeightedEntity("ENT-001", Tier.T1, 1.0d));

        WeightReadModelService service = new WeightReadModelService(repository);
        Map<Tier, TierWeightView> all = service.viewForAllTiers();

        assertEquals(3, all.size());
        assertTrue(all.containsKey(Tier.T1));
        assertTrue(all.containsKey(Tier.T2));
        assertTrue(all.containsKey(Tier.T3));
        assertTrue(all.get(Tier.T2).entities().isEmpty());
        assertTrue(all.get(Tier.T3).entities().isEmpty());
    }
}
