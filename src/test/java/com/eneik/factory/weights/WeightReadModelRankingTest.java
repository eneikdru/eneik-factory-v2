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
 * Integration test for the ranking path of {@link WeightReadModelService}.
 *
 * <p>Seeds a repository with mixed tiers and asserts that the returned order
 * matches the effective weights, that ties are broken deterministically by
 * entity id, and that the read model never recomputes a weight independently
 * of the seeded value.</p>
 */
class WeightReadModelRankingTest {

    /** In-memory repository that records every tier it was asked for. */
    private static final class RecordingRepository implements WeightedEntityRepository {

        private final Map<Tier, List<WeightedEntity>> byTier;
        private final List<Tier> queried = new ArrayList<>();

        RecordingRepository(Map<Tier, List<WeightedEntity>> byTier) {
            this.byTier = byTier;
        }

        @Override
        public List<WeightedEntity> findByTier(Tier tier) {
            queried.add(tier);
            List<WeightedEntity> entities = byTier.get(tier);
            return entities == null ? List.of() : entities;
        }

        List<Tier> queried() {
            return queried;
        }
    }

    private static WeightedEntity entity(String id, Tier tier, double effectiveWeight) {
        return new WeightedEntity(id, tier, effectiveWeight);
    }

    @Test
    @DisplayName("Entities are returned in descending effective-weight order")
    void entitiesAreSortedByEffectiveWeightDescending() {
        Tier tier = Tier.T1;
        List<WeightedEntity> seeded = List.of(
                entity("ENT-001", tier, 1.0d),
                entity("ENT-002", tier, 1.5d),
                entity("ENT-003", tier, 1.2d));
        RecordingRepository repository = new RecordingRepository(Map.of(tier, seeded));
        WeightReadModelService service = new WeightReadModelService(repository);

        TierWeightView view = service.viewForTier(tier);

        List<WeightedEntity> ranked = view.entities();
        assertEquals(3, ranked.size());
        assertEquals("ENT-002", ranked.get(0).entityId());
        assertEquals("ENT-003", ranked.get(1).entityId());
        assertEquals("ENT-001", ranked.get(2).entityId());
    }

    @Test
    @DisplayName("Ties are broken deterministically by entity id")
    void tiesAreBrokenByEntityId() {
        Tier tier = Tier.T2;
        List<WeightedEntity> seeded = List.of(
                entity("ENT-010", tier, 2.5d),
                entity("ENT-002", tier, 2.5d),
                entity("ENT-007", tier, 2.5d));
        RecordingRepository repository = new RecordingRepository(Map.of(tier, seeded));
        WeightReadModelService service = new WeightReadModelService(repository);

        List<WeightedEntity> ranked = service.viewForTier(tier).entities();

        assertEquals("ENT-002", ranked.get(0).entityId());
        assertEquals("ENT-007", ranked.get(1).entityId());
        assertEquals("ENT-010", ranked.get(2).entityId());
    }

    @Test
    @DisplayName("The read model echoes the seeded effective weight, never recomputing it")
    void readModelDoesNotRecomputeWeight() {
        Tier tier = Tier.T3;
        // A deliberately non-canonical value: if the read model recomputed from
        // base * multiplier it would produce 5.0, not 7.25.
        WeightedEntity seeded = entity("ENT-042", tier, 7.25d);
        RecordingRepository repository = new RecordingRepository(Map.of(tier, List.of(seeded)));
        WeightReadModelService service = new WeightReadModelService(repository);

        WeightedEntity returned = service.viewForTier(tier).entities().get(0);

        assertEquals(7.25d, returned.effectiveWeight(), 1e-9);
    }

    @Test
    @DisplayName("An empty tier yields an empty view, not an error")
    void emptyTierYieldsEmptyView() {
        RecordingRepository repository = new RecordingRepository(Map.of());
        WeightReadModelService service = new WeightReadModelService(repository);

        TierWeightView view = service.viewForTier(Tier.T1);

        assertTrue(view.entities().isEmpty());
        assertEquals(Tier.T1, view.tier());
    }

    @Test
    @DisplayName("An unknown tier name raises UnknownTierException")
    void unknownTierNameIsRejected() {
        RecordingRepository repository = new RecordingRepository(Map.of());
        WeightReadModelService service = new WeightReadModelService(repository);

        assertThrows(UnknownTierException.class, () -> service.viewForTier("T9"));
    }

    @Test
    @DisplayName("viewForAllTiers queries every tier exactly once")
    void viewForAllTiersQueriesEveryTierOnce() {
        RecordingRepository repository = new RecordingRepository(Map.of());
        WeightReadModelService service = new WeightReadModelService(repository);

        Map<Tier, TierWeightView> all = service.viewForAllTiers();

        assertEquals(Tier.values().length, all.size());
        assertEquals(Tier.values().length, repository.queried().size());
        for (Tier tier : Tier.values()) {
            assertTrue(all.containsKey(tier), "missing view for tier " + tier);
        }
    }
}
