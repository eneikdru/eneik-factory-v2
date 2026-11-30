package com.eneik.factory.weights;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Integration test for the ranking path of {@link WeightReadModelService}.
 *
 * <p>Seeds a repository with mixed-tier entities and asserts the returned order
 * matches the effective weights carried by the entities. The read model must
 * order by the stored effective weight and must never recompute a weight
 * independently (BARCAN-TAG-06: prove the consumer trusts the single canonical
 * calculator's output).</p>
 */
class WeightReadModelRankingTest {

    private static final double EPSILON = 1e-9d;

    /** In-memory repository that records how many times it was queried. */
    private static final class RecordingRepository implements WeightedEntityRepository {
        private final List<WeightedEntity> entities;
        private int queries;

        RecordingRepository(List<WeightedEntity> entities) {
            this.entities = entities;
        }

        @Override
        public List<WeightedEntity> findByTier(Tier tier) {
            queries++;
            List<WeightedEntity> result = new ArrayList<>();
            for (WeightedEntity entity : entities) {
                if (entity.tier() == tier) {
                    result.add(entity);
                }
            }
            return result;
        }
    }

    @Test
    @DisplayName("Mixed-tier ranking orders by effective weight descending")
    void rankingOrdersByEffectiveWeightDescending() {
        List<WeightedEntity> seeded = List.of(
                new WeightedEntity("ENT-001", Tier.T1, 1.0d),
                new WeightedEntity("ENT-002", Tier.T1, 1.5d),
                new WeightedEntity("ENT-003", Tier.T1, 0.5d),
                new WeightedEntity("ENT-031", Tier.T2, 2.5d),
                new WeightedEntity("ENT-032", Tier.T2, 4.0d),
                new WeightedEntity("ENT-061", Tier.T3, 5.0d),
                new WeightedEntity("ENT-062", Tier.T3, 8.0d));
        RecordingRepository repository = new RecordingRepository(seeded);
        WeightReadModelService service = new WeightReadModelService(repository);

        TierWeightView t1 = service.viewForTier(Tier.T1);
        assertEquals(List.of("ENT-002", "ENT-001", "ENT-003"), ids(t1));
        assertDescending(t1);

        TierWeightView t2 = service.viewForTier(Tier.T2);
        assertEquals(List.of("ENT-032", "ENT-031"), ids(t2));
        assertDescending(t2);

        TierWeightView t3 = service.viewForTier(Tier.T3);
        assertEquals(List.of("ENT-062", "ENT-061"), ids(t3));
        assertDescending(t3);
    }

    @Test
    @DisplayName("Read model echoes the stored effective weight without recomputation")
    void readModelDoesNotRecomputeWeight() {
        // A deliberately non-canonical weight proves the read model trusts the
        // stored value rather than recomputing base * multiplier.
        WeightedEntity stored = new WeightedEntity("ENT-001", Tier.T1, 1.234d);
        RecordingRepository repository = new RecordingRepository(List.of(stored));
        WeightReadModelService service = new WeightReadModelService(repository);

        TierWeightView view = service.viewForTier(Tier.T1);
        assertEquals(1, view.entities().size());
        assertEquals(1.234d, view.entities().get(0).effectiveWeight(), EPSILON);
    }

    @Test
    @DisplayName("viewForAllTiers queries each tier exactly once")
    void viewForAllTiersQueriesEachTierOnce() {
        RecordingRepository repository = new RecordingRepository(List.of(
                new WeightedEntity("ENT-001", Tier.T1, 1.0d),
                new WeightedEntity("ENT-031", Tier.T2, 2.5d),
                new WeightedEntity("ENT-061", Tier.T3, 5.0d)));
        WeightReadModelService service = new WeightReadModelService(repository);

        Map<Tier, TierWeightView> all = service.viewForAllTiers();
        assertEquals(3, all.size());
        assertEquals(3, repository.queries);
        assertTrue(all.containsKey(Tier.T1));
        assertTrue(all.containsKey(Tier.T2));
        assertTrue(all.containsKey(Tier.T3));
    }

    private static List<String> ids(TierWeightView view) {
        List<String> ids = new ArrayList<>();
        for (WeightedEntity entity : view.entities()) {
            ids.add(entity.entityId());
        }
        return ids;
    }

    private static void assertDescending(TierWeightView view) {
        List<WeightedEntity> entities = view.entities();
        for (int i = 1; i < entities.size(); i++) {
            double previous = entities.get(i - 1).effectiveWeight();
            double current = entities.get(i).effectiveWeight();
            assertTrue(previous >= current - EPSILON,
                    "Order violated at index " + i + ": " + previous + " < " + current);
        }
    }
}
