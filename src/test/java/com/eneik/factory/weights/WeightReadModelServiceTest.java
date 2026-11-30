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

    /** In-memory port that records how many times it was asked for a tier. */
    private static final class RecordingRepository implements WeightedEntityRepository {

        private final Map<Tier, List<WeightedEntity>> byTier = new EnumMap<>(Tier.class);
        private final List<Tier> requested = new ArrayList<>();

        void put(Tier tier, WeightedEntity... entities) {
            byTier.computeIfAbsent(tier, key -> new ArrayList<>()).addAll(List.of(entities));
        }

        @Override
        public List<WeightedEntity> findByTierOrderByEffectiveWeightDesc(Tier tier) {
            requested.add(tier);
            return new ArrayList<>(byTier.getOrDefault(tier, List.of()));
        }
    }

    @Test
    void groupsByTierAndSortsByEffectiveWeightDescending() {
        RecordingRepository repository = new RecordingRepository();
        repository.put(Tier.T3,
                new WeightedEntity("ENT-003", Tier.T3, 5.0),
                new WeightedEntity("ENT-001", Tier.T3, 8.0),
                new WeightedEntity("ENT-002", Tier.T3, 6.5));
        repository.put(Tier.T2,
                new WeightedEntity("ENT-010", Tier.T2, 2.5),
                new WeightedEntity("ENT-011", Tier.T2, 4.0));
        repository.put(Tier.T1,
                new WeightedEntity("ENT-020", Tier.T1, 1.0));

        WeightReadModelService service = new WeightReadModelService(repository);
        List<TierWeightView> views = service.readAllTiers();

        assertEquals(List.of(Tier.T1, Tier.T2, Tier.T3),
                views.stream().map(TierWeightView::getTier).toList());

        TierWeightView t3 = views.get(2);
        assertEquals(List.of("ENT-001", "ENT-002", "ENT-003"),
                t3.getEntities().stream().map(WeightedEntity::getEntityCode).toList());
        assertEquals(8.0, t3.getEntities().get(0).getEffectiveWeight(), 1e-9);

        TierWeightView t2 = views.get(1);
        assertEquals(List.of("ENT-011", "ENT-010"),
                t2.getEntities().stream().map(WeightedEntity::getEntityCode).toList());

        TierWeightView t1 = views.get(0);
        assertEquals(1, t1.getEntities().size());
    }

    @Test
    void emptyTierIsEchoedWithEmptyCollection() {
        RecordingRepository repository = new RecordingRepository();
        repository.put(Tier.T3, new WeightedEntity("ENT-001", Tier.T3, 5.0));

        WeightReadModelService service = new WeightReadModelService(repository);
        TierWeightView t2 = service.readTier("T2");

        assertEquals(Tier.T2, t2.getTier());
        assertTrue(t2.getEntities().isEmpty());
    }

    @Test
    void unknownTierIsRejected() {
        WeightReadModelService service = new WeightReadModelService(new RecordingRepository());

        UnknownTierException error = assertThrows(UnknownTierException.class,
                () -> service.readTier("T9"));
        assertEquals("T9", error.getRequestedTier());

        assertThrows(UnknownTierException.class, () -> service.readTier((String) null));
        assertThrows(UnknownTierException.class, () -> service.readTier("  "));
    }

    @Test
    void wireValueParsingIsStrictButCaseInsensitive() {
        assertEquals(Tier.T3, Tier.requireWireValue("t3"));
        assertEquals(Tier.T1, Tier.requireWireValue(" T1 "));
        assertThrows(UnknownTierException.class, () -> Tier.requireWireValue("T4"));
    }

    @Test
    void readDelegatesToRepositoryPerTierWithoutFullScan() {
        RecordingRepository repository = new RecordingRepository();
        repository.put(Tier.T1, new WeightedEntity("ENT-020", Tier.T1, 1.0));
        repository.put(Tier.T2, new WeightedEntity("ENT-010", Tier.T2, 2.5));
        repository.put(Tier.T3, new WeightedEntity("ENT-001", Tier.T3, 5.0));

        WeightReadModelService service = new WeightReadModelService(repository);
        service.readAllTiers();

        assertEquals(List.of(Tier.T1, Tier.T2, Tier.T3), repository.requested);
    }

    @Test
    void equalWeightsAreOrderedDeterministicallyByEntityCode() {
        RecordingRepository repository = new RecordingRepository();
        repository.put(Tier.T3,
                new WeightedEntity("ENT-002", Tier.T3, 5.0),
                new WeightedEntity("ENT-001", Tier.T3, 5.0));

        WeightReadModelService service = new WeightReadModelService(repository);
        TierWeightView view = service.readTier(Tier.T3);

        assertEquals(List.of("ENT-001", "ENT-002"),
                view.getEntities().stream().map(WeightedEntity::getEntityCode).toList());
    }
}
