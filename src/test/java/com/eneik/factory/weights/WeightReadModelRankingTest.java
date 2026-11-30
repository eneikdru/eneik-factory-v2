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
 * Integration-style test of the ranking path: the read model must order by the
 * stored effective weight and must never recompute a weight independently.
 *
 * <p>BARCAN-TAG-06: the repository is a spy that records every call, so a
 * consumer that recomputed a weight would have to call the calculator — which
 * it cannot, because the read model has no calculator dependency. The test
 * proves the ordering is derived purely from the values the repository returns.</p>
 */
class WeightReadModelRankingTest {

    /** Repository stub that records the tiers it was asked for. */
    private static final class RecordingRepository implements WeightedEntityRepository {

        private final Map<Tier, List<WeightedEntity>> byTier;
        private final List<Tier> queriedTiers = new ArrayList<>();

        RecordingRepository(Map<Tier, List<WeightedEntity>> byTier) {
            this.byTier = byTier;
        }

        @Override
        public List<WeightedEntity> findByTier(Tier tier) {
            queriedTiers.add(tier);
            return byTier.getOrDefault(tier, List.of());
        }
    }

    @Test
    @DisplayName("Mixed-tier ranking orders by effective weight descending")
    void mixedTierRankingOrdersByEffectiveWeight() {
        RecordingRepository repository = new RecordingRepository(Map.of(
                Tier.T1, List.of(
                        new WeightedEntity("ENT-001", Tier.T1, 1.0d),
                        new WeightedEntity("ENT-002", Tier.T1, 1.5d)),
                Tier.T2, List.of(
                        new WeightedEntity("ENT-031", Tier.T2, 2.5d),
                        new WeightedEntity("ENT-032", Tier.T2, 4.0d)),
                Tier.T3, List.of(
                        new WeightedEntity("ENT-061", Tier.T3, 5.0d),
                        new WeightedEntity("ENT-062", Tier.T3, 8.0d))));

        WeightReadModelService service = new WeightReadModelService(repository);
        Map<Tier, TierWeightView> all = service.viewForAllTiers();

        assertEquals(List.of("ENT-002", "ENT-001"), ids(all.get(Tier.T1)),
                "T1 must be ordered by effective weight descending");
        assertEquals(List.of("ENT-032", "ENT-031"), ids(all.get(Tier.T2)),
                "T2 must be ordered by effective weight descending");
        assertEquals(List.of("ENT-062", "ENT-061"), ids(all.get(Tier.T3)),
                "T3 must be ordered by effective weight descending");
    }

    @Test
    @DisplayName("The read model returns the stored weights verbatim, never recomputed")
    void readModelDoesNotRecomputeWeights() {
        // Deliberately inconsistent with base*multiplier: if the read model
        // recomputed, these values would change. It must echo them exactly.
        RecordingRepository repository = new RecordingRepository(Map.of(
                Tier.T1, List.of(new WeightedEntity("ENT-001", Tier.T1, 0.42d))));

        WeightReadModelService service = new WeightReadModelService(repository);
        TierWeightView view = service.viewForTier(Tier.T1);

        assertEquals(1, view.entities().size());
        assertEquals(0.42d, view.entities().get(0).effectiveWeight(), 0.0d,
                "the read model must not recompute the effective weight");
    }

    @Test
    @DisplayName("Ties are broken deterministically by entity id")
    void tiesAreBrokenByEntityId() {
        RecordingRepository repository = new RecordingRepository(Map.of(
                Tier.T2, List.of(
                        new WeightedEntity("ENT-033", Tier.T2, 3.0d),
                        new WeightedEntity("ENT-031", Tier.T2, 3.0d),
                        new WeightedEntity("ENT-032", Tier.T2, 3.0d))));

        WeightReadModelService service = new WeightReadModelService(repository);
        TierWeightView view = service.viewForTier(Tier.T2);

        assertEquals(List.of("ENT-031", "ENT-032", "ENT-033"), ids(view));
    }

    @Test
    @DisplayName("An empty tier yields an empty view, not an error")
    void emptyTierYieldsEmptyView() {
        RecordingRepository repository = new RecordingRepository(Map.of());
        WeightReadModelService service = new WeightReadModelService(repository);

        TierWeightView view = service.viewForTier(Tier.T3);
        assertTrue(view.entities().isEmpty());
        assertEquals(Tier.T3, view.tier());
    }

    @Test
    @DisplayName("An unknown tier name raises UnknownTierException")
    void unknownTierRaisesTypedError() {
        RecordingRepository repository = new RecordingRepository(Map.of());
        WeightReadModelService service = new WeightReadModelService(repository);

        assertThrows(UnknownTierException.class, () -> service.viewForTier("T9"));
    }

    @Test
    @DisplayName("The read model queries the repository per tier, not once for all")
    void readModelQueriesPerTier() {
        RecordingRepository repository = new RecordingRepository(Map.of());
        WeightReadModelService service = new WeightReadModelService(repository);

        service.viewForAllTiers();

        assertEquals(3, repository.queriedTiers.size(),
                "each tier must be fetched with its own filtered query");
        assertTrue(repository.queriedTiers.containsAll(List.of(Tier.T1, Tier.T2, Tier.T3)));
    }

    private static List<String> ids(TierWeightView view) {
        List<String> result = new ArrayList<>();
        for (WeightedEntity entity : view.entities()) {
            result.add(entity.entityId());
        }
        return result;
    }
}
