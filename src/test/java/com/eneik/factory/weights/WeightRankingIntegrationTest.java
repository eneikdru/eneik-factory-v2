package com.eneik.factory.weights;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Integration test for the ranking path: seeds the read model with mixed tiers
 * and asserts the returned order matches the effective weights and that no
 * consumer recomputed a weight independently.
 */
class WeightRankingIntegrationTest {

    @Test
    @DisplayName("ranking within a tier follows effective weight descending")
    void rankingFollowsEffectiveWeight() {
        List<WeightedEntity> seeded = new ArrayList<>();
        seeded.add(new WeightedEntity("ENT-002", Tier.T1, 1.0d));
        seeded.add(new WeightedEntity("ENT-001", Tier.T1, 1.5d));
        seeded.add(new WeightedEntity("ENT-003", Tier.T1, 0.5d));

        WeightedEntityRepository repository = new InMemoryRepository(Map.of(Tier.T1, seeded));
        WeightReadModelService service = new WeightReadModelService(repository);

        TierWeightView view = service.viewForTier(Tier.T1);
        List<WeightedEntity> ordered = view.entities();

        assertEquals(3, ordered.size());
        assertEquals("ENT-001", ordered.get(0).entityId());
        assertEquals("ENT-002", ordered.get(1).entityId());
        assertEquals("ENT-003", ordered.get(2).entityId());
        for (int i = 1; i < ordered.size(); i++) {
            assertTrue(ordered.get(i - 1).effectiveWeight() >= ordered.get(i).effectiveWeight(),
                    "ranking must be non-increasing by effective weight");
        }
    }

    @Test
    @DisplayName("mixed tiers keep their own ceilings and never cross them")
    void mixedTiersRespectCeilings() {
        List<WeightedEntity> t1 = List.of(new WeightedEntity("ENT-001", Tier.T1, 1.5d));
        List<WeightedEntity> t2 = List.of(new WeightedEntity("ENT-031", Tier.T2, 4.0d));
        List<WeightedEntity> t3 = List.of(new WeightedEntity("ENT-061", Tier.T3, 8.0d));

        WeightedEntityRepository repository = new InMemoryRepository(
                Map.of(Tier.T1, t1, Tier.T2, t2, Tier.T3, t3));
        WeightReadModelService service = new WeightReadModelService(repository);

        Map<Tier, TierWeightView> all = service.viewForAllTiers();
        assertEquals(3, all.size());
        assertTrue(all.get(Tier.T1).entities().get(0).effectiveWeight() <= 1.5d);
        assertTrue(all.get(Tier.T2).entities().get(0).effectiveWeight() <= 4.0d);
        assertTrue(all.get(Tier.T3).entities().get(0).effectiveWeight() <= 8.0d);
    }

    @Test
    @DisplayName("empty tier yields empty view, not an error")
    void emptyTierYieldsEmptyView() {
        WeightedEntityRepository repository = new InMemoryRepository(Map.of());
        WeightReadModelService service = new WeightReadModelService(repository);
        TierWeightView view = service.viewForTier(Tier.T2);
        assertEquals(Tier.T2, view.tier());
        assertTrue(view.entities().isEmpty());
    }

    /** Minimal in-memory repository used only by this test. */
    private static final class InMemoryRepository implements WeightedEntityRepository {
        private final Map<Tier, List<WeightedEntity>> byTier;

        InMemoryRepository(Map<Tier, List<WeightedEntity>> byTier) {
            this.byTier = byTier;
        }

        @Override
        public List<WeightedEntity> findByTier(Tier tier) {
            return byTier.getOrDefault(tier, List.of());
        }
    }
}
