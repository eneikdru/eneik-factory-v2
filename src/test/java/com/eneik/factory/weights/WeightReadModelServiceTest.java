package com.eneik.factory.weights;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WeightReadModelServiceTest {

    private static final double EPSILON = 1e-9d;

    /** Deterministic in-memory repository: fixed fixtures, no clock, no random. */
    private static final class FixedRepository implements WeightedEntityRepository {

        private final Map<Tier, List<WeightedEntity>> byTier;
        private int findByTierCalls;

        FixedRepository(Map<Tier, List<WeightedEntity>> byTier) {
            this.byTier = byTier;
        }

        @Override
        public List<WeightedEntity> findByTier(Tier tier) {
            findByTierCalls++;
            List<WeightedEntity> entities = byTier.get(tier);
            return entities == null ? List.of() : new ArrayList<>(entities);
        }
    }

    private static WeightedEntity entity(String id, Tier tier, double weight) {
        return new WeightedEntity(id, tier, weight);
    }

    @Test
    void groupsByTierAndSortsByEffectiveWeightDescending() {
        FixedRepository repository = new FixedRepository(Map.of(
                Tier.T1, List.of(entity("ENT-001", Tier.T1, 1.0d), entity("ENT-002", Tier.T1, 1.5d)),
                Tier.T2, List.of(entity("ENT-010", Tier.T2, 2.5d), entity("ENT-011", Tier.T2, 4.0d)),
                Tier.T3, List.of(entity("ENT-020", Tier.T3, 5.0d), entity("ENT-021", Tier.T3, 8.0d))));
        WeightReadModelService service = new WeightReadModelService(repository);

        Map<Tier, TierWeightView> views = service.viewForAllTiers();

        assertEquals(3, views.size());
        assertEquals("ENT-002", views.get(Tier.T1).entities().get(0).entityId());
        assertEquals("ENT-011", views.get(Tier.T2).entities().get(0).entityId());
        assertEquals("ENT-021", views.get(Tier.T3).entities().get(0).entityId());
        assertEquals(1.5d, views.get(Tier.T1).entities().get(0).effectiveWeight(), EPSILON);
        assertEquals(4.0d, views.get(Tier.T2).entities().get(0).effectiveWeight(), EPSILON);
        assertEquals(8.0d, views.get(Tier.T3).entities().get(0).effectiveWeight(), EPSILON);
    }

    @Test
    void emptyTierIsEchoedWithEmptyCollection() {
        FixedRepository repository = new FixedRepository(Map.of(
                Tier.T3, List.of(entity("ENT-020", Tier.T3, 5.0d))));
        WeightReadModelService service = new WeightReadModelService(repository);

        TierWeightView view = service.viewForTier(Tier.T1);

        assertEquals(Tier.T1, view.tier());
        assertTrue(view.entities().isEmpty());
    }

    @Test
    void unknownTierIsRejected() {
        WeightReadModelService service = new WeightReadModelService(new FixedRepository(Map.of()));

        assertThrows(UnknownTierException.class, () -> service.viewForTier("T9"));
        assertThrows(UnknownTierException.class, () -> service.viewForTier(""));
    }

    @Test
    void singleTierQueryDoesNotScanOtherTiers() {
        FixedRepository repository = new FixedRepository(Map.of(
                Tier.T1, List.of(entity("ENT-001", Tier.T1, 1.0d)),
                Tier.T2, List.of(entity("ENT-010", Tier.T2, 2.5d)),
                Tier.T3, List.of(entity("ENT-020", Tier.T3, 5.0d))));
        WeightReadModelService service = new WeightReadModelService(repository);

        service.viewForTier(Tier.T2);

        assertEquals(1, repository.findByTierCalls);
    }
}
