package com.eneik.factory.weights;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WeightReadModelServiceTest {

    /** In-memory repository: deterministic, no history rows, no I/O. */
    private static final class InMemoryRepository implements WeightedEntityRepository {
        private final Map<Tier, List<WeightedEntity>> byTier = new EnumMap<>(Tier.class);

        InMemoryRepository(List<WeightedEntity> entities) {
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
    void groupsByTierAndSortsByEffectiveWeightDescending() {
        List<WeightedEntity> stored = List.of(
                new WeightedEntity("ENT-001", Tier.T1, 1.0d),
                new WeightedEntity("ENT-002", Tier.T1, 1.5d),
                new WeightedEntity("ENT-003", Tier.T2, 2.5d),
                new WeightedEntity("ENT-004", Tier.T2, 4.0d),
                new WeightedEntity("ENT-005", Tier.T3, 5.0d),
                new WeightedEntity("ENT-006", Tier.T3, 8.0d));
        WeightReadModelService service = new WeightReadModelService(new InMemoryRepository(stored));

        Map<Tier, TierWeightView> views = service.viewAllTiers();

        assertEquals(List.of("ENT-002", "ENT-001"), codes(views.get(Tier.T1)));
        assertEquals(List.of("ENT-004", "ENT-003"), codes(views.get(Tier.T2)));
        assertEquals(List.of("ENT-006", "ENT-005"), codes(views.get(Tier.T3)));
    }

    @Test
    void emptyTierReturnsEmptyCollectionWithTierEchoed() {
        WeightReadModelService service = new WeightReadModelService(
                new InMemoryRepository(List.of(new WeightedEntity("ENT-001", Tier.T1, 1.0d))));

        TierWeightView view = service.viewForTier("T3");

        assertEquals(Tier.T3, view.tier());
        assertEquals("T3", view.tierCode());
        assertTrue(view.entities().isEmpty());
    }

    @Test
    void unknownTierRaisesContractError() {
        WeightReadModelService service = new WeightReadModelService(new InMemoryRepository(List.of()));

        UnknownTierException ex = assertThrows(UnknownTierException.class,
                () -> service.viewForTier("T9"));
        assertEquals("T9", ex.requestedTier());
    }

    @Test
    void blankTierRaisesContractError() {
        WeightReadModelService service = new WeightReadModelService(new InMemoryRepository(List.of()));

        assertThrows(UnknownTierException.class, () -> service.viewForTier("  "));
        assertThrows(UnknownTierException.class, () -> service.viewForTier(null));
    }

    @Test
    void tierCodeIsCaseInsensitiveAndTrimmed() {
        WeightReadModelService service = new WeightReadModelService(new InMemoryRepository(List.of()));

        assertEquals(Tier.T2, service.viewForTier(" t2 ").tier());
    }

    @Test
    void largeRegistryIsServedWithoutLoadingHistory() {
        List<WeightedEntity> stored = new ArrayList<>();
        for (int i = 0; i < 10_000; i++) {
            stored.add(new WeightedEntity("ENT-" + i, Tier.T3, 5.0d + (i % 3)));
        }
        WeightReadModelService service = new WeightReadModelService(new InMemoryRepository(stored));

        TierWeightView view = service.viewForTier("T3");

        assertEquals(10_000, view.entities().size());
        // Sorted descending: first element must be the maximum effective weight present.
        assertEquals(7.0d, view.entities().get(0).effectiveWeight(), 1e-9);
    }

    private static List<String> codes(TierWeightView view) {
        List<String> result = new ArrayList<>();
        for (WeightedEntity entity : view.entities()) {
            result.add(entity.entityCode());
        }
        return result;
    }
}
