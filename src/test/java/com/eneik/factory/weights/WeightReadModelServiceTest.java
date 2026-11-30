package com.eneik.factory.weights;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WeightReadModelServiceTest {

    /** Deterministic in-memory repository; records how many times it was asked for a tier. */
    private static final class RecordingRepository implements WeightedEntityRepository {
        private final List<WeightedEntity> stored;
        private final List<Tier> requestedTiers = new ArrayList<>();

        RecordingRepository(List<WeightedEntity> stored) {
            this.stored = List.copyOf(stored);
        }

        @Override
        public List<WeightedEntity> findByTier(Tier tier) {
            requestedTiers.add(tier);
            List<WeightedEntity> result = new ArrayList<>();
            for (WeightedEntity entity : stored) {
                if (entity.tier() == tier) {
                    result.add(entity);
                }
            }
            return result;
        }
    }

    private static WeightedEntity entity(String id, Tier tier, double effectiveWeight) {
        return new WeightedEntity(id, tier, effectiveWeight);
    }

    @Test
    void groupsByTierAndSortsByEffectiveWeightDescending() {
        RecordingRepository repository = new RecordingRepository(List.of(
                entity("ENT-001", Tier.T1, 1.0),
                entity("ENT-002", Tier.T1, 1.5),
                entity("ENT-003", Tier.T2, 2.5),
                entity("ENT-004", Tier.T2, 4.0),
                entity("ENT-005", Tier.T3, 5.0),
                entity("ENT-006", Tier.T3, 8.0)));
        WeightReadModelService service = new WeightReadModelService(repository);

        Map<Tier, TierWeightView> grouped = service.readGroupedByTier();

        assertEquals(List.of("ENT-002", "ENT-001"), ids(grouped.get(Tier.T1)));
        assertEquals(List.of("ENT-004", "ENT-003"), ids(grouped.get(Tier.T2)));
        assertEquals(List.of("ENT-006", "ENT-005"), ids(grouped.get(Tier.T3)));
    }

    @Test
    void emptyTierIsEchoedWithEmptyCollection() {
        RecordingRepository repository = new RecordingRepository(List.of(
                entity("ENT-001", Tier.T1, 1.0)));
        WeightReadModelService service = new WeightReadModelService(repository);

        TierWeightView view = service.readTier(Tier.T3);

        assertEquals(Tier.T3, view.tier());
        assertTrue(view.entities().isEmpty());
    }

    @Test
    void unknownTierIsRejected() {
        WeightReadModelService service = new WeightReadModelService(new RecordingRepository(List.of()));

        assertThrows(UnknownTierException.class, () -> service.readTier("T9"));
        assertThrows(UnknownTierException.class, () -> service.readTier(""));
        assertThrows(UnknownTierException.class, () -> service.readTier((String) null));
    }

    @Test
    void readsOneTierAtATimeWithoutLoadingAllHistory() {
        RecordingRepository repository = new RecordingRepository(List.of(
                entity("ENT-001", Tier.T1, 1.0),
                entity("ENT-002", Tier.T2, 2.5),
                entity("ENT-003", Tier.T3, 5.0)));
        WeightReadModelService service = new WeightReadModelService(repository);

        service.readTier(Tier.T2);

        assertEquals(List.of(Tier.T2), repository.requestedTiers);
    }

    private static List<String> ids(TierWeightView view) {
        List<String> ids = new ArrayList<>();
        for (WeightedEntity entity : view.entities()) {
            ids.add(entity.entityId());
        }
        return ids;
    }
}
