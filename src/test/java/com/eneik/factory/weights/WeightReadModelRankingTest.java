package com.eneik.factory.weights;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Integration-style falsification of the ranking path in
 * {@link WeightReadModelService}.
 *
 * <p>The registry is seeded with mixed tiers and the read model is asked to
 * rank them. The assertions attack the ordering: a consumer must never be able
 * to observe an order that disagrees with the effective weights, and no
 * consumer may recompute a weight independently of the read model.</p>
 *
 * <p>Note on types: this test lives in the {@code com.eneik.factory.weights}
 * package and therefore uses {@link com.eneik.factory.weights.Tier}, which is
 * the tier type the read model speaks. The calculator's
 * {@code com.eneik.factory.weight.Tier} is a different type and is not used
 * here.</p>
 */
class WeightReadModelRankingTest {

    /**
     * In-memory repository that returns a fixed, deliberately unsorted list so
     * the read model has to do the ordering itself.
     */
    private static final class FixedRepository implements WeightedEntityRepository {
        private final Map<Tier, List<WeightedEntity>> byTier;

        FixedRepository(Map<Tier, List<WeightedEntity>> byTier) {
            this.byTier = byTier;
        }

        @Override
        public List<WeightedEntity> findByTier(Tier tier) {
            return byTier.getOrDefault(tier, List.of());
        }
    }

    @Test
    @DisplayName("Ranking is descending by effective weight within a tier")
    void rankingIsDescendingWithinTier() {
        List<WeightedEntity> seeded = new ArrayList<>();
        seeded.add(new WeightedEntity("ENT-003", Tier.T1, 1.0d));
        seeded.add(new WeightedEntity("ENT-001", Tier.T1, 1.5d));
        seeded.add(new WeightedEntity("ENT-002", Tier.T1, 1.2d));

        WeightReadModelService service = new WeightReadModelService(
                new FixedRepository(Map.of(Tier.T1, seeded)));

        TierWeightView view = service.viewForTier(Tier.T1);
        List<WeightedEntity> ranked = view.entities();

        assertEquals(3, ranked.size());
        assertEquals("ENT-001", ranked.get(0).entityId());
        assertEquals("ENT-002", ranked.get(1).entityId());
        assertEquals("ENT-003", ranked.get(2).entityId());
    }

    @Test
    @DisplayName("Ties are broken deterministically by entity id")
    void tiesAreBrokenByEntityId() {
        List<WeightedEntity> seeded = new ArrayList<>();
        seeded.add(new WeightedEntity("ENT-009", Tier.T2, 2.5d));
        seeded.add(new WeightedEntity("ENT-004", Tier.T2, 2.5d));
        seeded.add(new WeightedEntity("ENT-007", Tier.T2, 2.5d));

        WeightReadModelService service = new WeightReadModelService(
                new FixedRepository(Map.of(Tier.T2, seeded)));

        List<WeightedEntity> ranked = service.viewForTier(Tier.T2).entities();
        assertEquals("ENT-004", ranked.get(0).entityId());
        assertEquals("ENT-007", ranked.get(1).entityId());
        assertEquals("ENT-009", ranked.get(2).entityId());
    }

    @Test
    @DisplayName("Mixed-tier seeding keeps each tier's ranking independent")
    void mixedTierSeedingKeepsRankingsIndependent() {
        Map<Tier, List<WeightedEntity>> seeded = Map.of(
                Tier.T1, List.of(
                        new WeightedEntity("ENT-101", Tier.T1, 1.0d),
                        new WeightedEntity("ENT-102", Tier.T1, 1.5d)),
                Tier.T2, List.of(
                        new WeightedEntity("ENT-201", Tier.T2, 4.0d),
                        new WeightedEntity("ENT-202", Tier.T2, 2.5d)),
                Tier.T3, List.of(
                        new WeightedEntity("ENT-301", Tier.T3, 8.0d),
                        new WeightedEntity("ENT-302", Tier.T3, 5.0d)));

        WeightReadModelService service = new WeightReadModelService(new FixedRepository(seeded));
        Map<Tier, TierWeightView> all = service.viewForAllTiers();

        assertEquals(3, all.size());
        assertEquals("ENT-102", all.get(Tier.T1).entities().get(0).entityId());
        assertEquals("ENT-201", all.get(Tier.T2).entities().get(0).entityId());
        assertEquals("ENT-301", all.get(Tier.T3).entities().get(0).entityId());
    }

    @Test
    @DisplayName("An empty tier yields an empty view, not an error")
    void emptyTierYieldsEmptyView() {
        WeightReadModelService service = new WeightReadModelService(new FixedRepository(Map.of()));
        TierWeightView view = service.viewForTier(Tier.T3);
        assertTrue(view.entities().isEmpty());
        assertEquals(Tier.T3, view.tier());
    }

    @Test
    @DisplayName("An unknown tier name is rejected with a typed error")
    void unknownTierNameIsRejected() {
        WeightReadModelService service = new WeightReadModelService(new FixedRepository(Map.of()));
        assertThrows(UnknownTierException.class, () -> service.viewForTier("T9"));
    }
}
