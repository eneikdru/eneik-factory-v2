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
 * Integration-style test for the ranking path of {@link WeightReadModelService}.
 *
 * <p>Seeds the registry port with mixed tiers and asserts that the returned
 * order matches the effective weights supplied by the repository, and that the
 * read model never recomputes a weight independently (the values it returns are
 * exactly the values the repository supplied).</p>
 */
class WeightReadModelRankingTest {

    private static final double EPSILON = 1e-9d;

    /** In-memory repository that records what it was asked for. */
    private static final class SeededRepository implements WeightedEntityRepository {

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
    @DisplayName("Mixed-tier ranking returns entities sorted by effective weight descending")
    void rankingSortsByEffectiveWeightDescending() {
        SeededRepository repository = new SeededRepository();
        repository.seed(Tier.T1,
                new WeightedEntity("ENT-001", Tier.T1, 1.0d),
                new WeightedEntity("ENT-002", Tier.T1, 1.5d),
                new WeightedEntity("ENT-003", Tier.T1, 1.2d));
        repository.seed(Tier.T2,
                new WeightedEntity("ENT-031", Tier.T2, 2.5d),
                new WeightedEntity("ENT-032", Tier.T2, 4.0d));
        repository.seed(Tier.T3,
                new WeightedEntity("ENT-061", Tier.T3, 5.0d),
                new WeightedEntity("ENT-062", Tier.T3, 8.0d),
                new WeightedEntity("ENT-063", Tier.T3, 6.5d));

        WeightReadModelService service = new WeightReadModelService(repository);

        TierWeightView t1 = service.viewForTier(Tier.T1);
        TierWeightView t2 = service.viewForTier(Tier.T2);
        TierWeightView t3 = service.viewForTier(Tier.T3);

        assertEquals(List.of("ENT-002", "ENT-003", "ENT-001"), ids(t1.entities()));
        assertEquals(List.of("ENT-032", "ENT-031"), ids(t2.entities()));
        assertEquals(List.of("ENT-062", "ENT-063", "ENT-061"), ids(t3.entities()));
    }

    @Test
    @DisplayName("Read model returns the repository's weights verbatim, never recomputing")
    void readModelDoesNotRecomputeWeights() {
        SeededRepository repository = new SeededRepository();
        // Deliberately non-canonical values: if the read model recomputed from
        // base*multiplier it would produce different numbers.
        repository.seed(Tier.T1, new WeightedEntity("ENT-001", Tier.T1, 1.234d));
        repository.seed(Tier.T2, new WeightedEntity("ENT-031", Tier.T2, 3.21d));
        repository.seed(Tier.T3, new WeightedEntity("ENT-061", Tier.T3, 7.77d));

        WeightReadModelService service = new WeightReadModelService(repository);

        assertEquals(1.234d, service.viewForTier(Tier.T1).entities().get(0).effectiveWeight(), EPSILON);
        assertEquals(3.21d, service.viewForTier(Tier.T2).entities().get(0).effectiveWeight(), EPSILON);
        assertEquals(7.77d, service.viewForTier(Tier.T3).entities().get(0).effectiveWeight(), EPSILON);
    }

    @Test
    @DisplayName("Ties are broken deterministically by entity id")
    void tiesBrokenByEntityId() {
        SeededRepository repository = new SeededRepository();
        repository.seed(Tier.T1,
                new WeightedEntity("ENT-003", Tier.T1, 1.5d),
                new WeightedEntity("ENT-001", Tier.T1, 1.5d),
                new WeightedEntity("ENT-002", Tier.T1, 1.5d));

        WeightReadModelService service = new WeightReadModelService(repository);
        assertEquals(List.of("ENT-001", "ENT-002", "ENT-003"),
                ids(service.viewForTier(Tier.T1).entities()));
    }

    @Test
    @DisplayName("Every tier is present in the all-tiers view, including empty tiers")
    void allTiersViewIncludesEmptyTiers() {
        SeededRepository repository = new SeededRepository();
        repository.seed(Tier.T2, new WeightedEntity("ENT-031", Tier.T2, 2.5d));

        WeightReadModelService service = new WeightReadModelService(repository);
        Map<Tier, TierWeightView> all = service.viewForAllTiers();

        assertEquals(3, all.size());
        assertTrue(all.containsKey(Tier.T1));
        assertTrue(all.containsKey(Tier.T2));
        assertTrue(all.containsKey(Tier.T3));
        assertTrue(all.get(Tier.T1).entities().isEmpty());
        assertTrue(all.get(Tier.T3).entities().isEmpty());
        assertEquals(1, all.get(Tier.T2).entities().size());
    }

    @Test
    @DisplayName("Tier order across the read model respects T3 > T2 > T1 ceilings")
    void tierOrderRespectsCeilings() {
        SeededRepository repository = new SeededRepository();
        repository.seed(Tier.T1, new WeightedEntity("ENT-001", Tier.T1, Tier.T1.ceiling()));
        repository.seed(Tier.T2, new WeightedEntity("ENT-031", Tier.T2, Tier.T2.ceiling()));
        repository.seed(Tier.T3, new WeightedEntity("ENT-061", Tier.T3, Tier.T3.ceiling()));

        WeightReadModelService service = new WeightReadModelService(repository);

        double t1 = service.viewForTier(Tier.T1).entities().get(0).effectiveWeight();
        double t2 = service.viewForTier(Tier.T2).entities().get(0).effectiveWeight();
        double t3 = service.viewForTier(Tier.T3).entities().get(0).effectiveWeight();

        assertTrue(t3 > t2, "T3 ceiling must outrank T2 ceiling: " + t3 + " vs " + t2);
        assertTrue(t2 > t1, "T2 ceiling must outrank T1 ceiling: " + t2 + " vs " + t1);
    }

    private static List<String> ids(List<WeightedEntity> entities) {
        List<String> ids = new ArrayList<>(entities.size());
        for (WeightedEntity entity : entities) {
            ids.add(entity.entityId());
        }
        return ids;
    }
}
