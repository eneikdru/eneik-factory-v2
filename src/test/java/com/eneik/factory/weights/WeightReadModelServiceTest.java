package com.eneik.factory.weights;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class WeightReadModelServiceTest {

    private static final class InMemoryRepository implements WeightedEntityRepository {
        private final Map<Tier, List<WeightedEntity>> byTier;

        InMemoryRepository(Map<Tier, List<WeightedEntity>> byTier) {
            this.byTier = byTier;
        }

        @Override
        public Stream<WeightedEntity> streamByTier(Tier tier) {
            return byTier.getOrDefault(tier, List.of()).stream();
        }
    }

    @Test
    void groupsByTierAndSortsByEffectiveWeightDescending() {
        InMemoryRepository repo = new InMemoryRepository(Map.of(
                Tier.T3, List.of(
                        new WeightedEntity("ENT-003", Tier.T3, 5.0),
                        new WeightedEntity("ENT-001", Tier.T3, 7.5),
                        new WeightedEntity("ENT-002", Tier.T3, 6.0)),
                Tier.T2, List.of(
                        new WeightedEntity("ENT-010", Tier.T2, 2.5),
                        new WeightedEntity("ENT-011", Tier.T2, 3.5)),
                Tier.T1, List.of(
                        new WeightedEntity("ENT-020", Tier.T1, 1.0))));

        WeightReadModelService service = new WeightReadModelService(repo);

        TierWeightView t3 = service.readTier("T3");
        assertEquals("T3", t3.tierDesignator());
        assertEquals(List.of("ENT-001", "ENT-002", "ENT-003"),
                t3.entities().stream().map(WeightedEntity::entityId).toList());

        TierWeightView t2 = service.readTier("T2");
        assertEquals(List.of("ENT-011", "ENT-010"),
                t2.entities().stream().map(WeightedEntity::entityId).toList());

        TierWeightView t1 = service.readTier("T1");
        assertEquals(List.of("ENT-020"),
                t1.entities().stream().map(WeightedEntity::entityId).toList());
    }

    @Test
    void emptyTierReturnsEmptyCollectionWithTierEchoed() {
        InMemoryRepository repo = new InMemoryRepository(Map.of());
        WeightReadModelService service = new WeightReadModelService(repo);

        TierWeightView view = service.readTier("T2");

        assertEquals("T2", view.tierDesignator());
        assertTrue(view.entities().isEmpty());
    }

    @Test
    void unknownTierRaisesContractError() {
        WeightReadModelService service = new WeightReadModelService(new InMemoryRepository(Map.of()));

        UnknownTierException ex = assertThrows(UnknownTierException.class,
                () -> service.readTier("T9"));
        assertEquals("T9", ex.requestedTier());
    }

    @Test
    void readAllTiersReturnsEveryTierGrouped() {
        InMemoryRepository repo = new InMemoryRepository(Map.of(
                Tier.T3, List.of(new WeightedEntity("ENT-001", Tier.T3, 5.0))));
        WeightReadModelService service = new WeightReadModelService(repo);

        List<TierWeightView> views = service.readAllTiers();

        List<String> designators = new ArrayList<>();
        for (TierWeightView view : views) {
            designators.add(view.tierDesignator());
        }
        assertEquals(List.of("T1", "T2", "T3"), designators);
    }
}
