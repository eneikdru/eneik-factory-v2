package com.eneik.factory.weights;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

class WeightReadModelServiceTest {

    /**
     * In-memory repository that records how many times each tier was queried,
     * so the test can prove the read model does not scan all tiers to answer a
     * single-tier query.
     */
    private static final class RecordingRepository implements WeightedEntityRepository {

        private final Map<Tier, List<WeightedEntity>> byTier = new EnumMap<>(Tier.class);
        private final AtomicInteger calls = new AtomicInteger();

        RecordingRepository(List<WeightedEntity> entities) {
            for (Tier tier : Tier.values()) {
                byTier.put(tier, new ArrayList<>());
            }
            for (WeightedEntity entity : entities) {
                byTier.get(entity.tier()).add(entity);
            }
        }

        @Override
        public List<WeightedEntity> findByTier(Tier tier) {
            calls.incrementAndGet();
            return new ArrayList<>(byTier.get(tier));
        }

        int calls() {
            return calls.get();
        }
    }

    @Test
    void groupsByTierAndSortsByEffectiveWeightDescending() {
        List<WeightedEntity> entities = List.of(
                new WeightedEntity("ENT-001", Tier.T1, 1.0d),
                new WeightedEntity("ENT-002", Tier.T1, 1.4d),
                new WeightedEntity("ENT-003", Tier.T2, 2.5d),
                new WeightedEntity("ENT-004", Tier.T2, 3.9d),
                new WeightedEntity("ENT-005", Tier.T3, 5.0d),
                new WeightedEntity("ENT-006", Tier.T3, 7.5d));
        WeightReadModelService service = new WeightReadModelService(new RecordingRepository(entities));

        Map<Tier, TierWeightView> all = service.viewForAllTiers();

        assertEquals(List.of("ENT-002", "ENT-001"), ids(all.get(Tier.T1)));
        assertEquals(List.of("ENT-004", "ENT-003"), ids(all.get(Tier.T2)));
        assertEquals(List.of("ENT-006", "ENT-005"), ids(all.get(Tier.T3)));
    }

    @Test
    void emptyTierReturnsEmptyCollectionWithTierEchoed() {
        WeightReadModelService service = new WeightReadModelService(
                new RecordingRepository(List.of(new WeightedEntity("ENT-001", Tier.T3, 5.0d))));

        TierWeightView view = service.viewForTier(Tier.T1);

        assertEquals(Tier.T1, view.tier());
        assertNotNull(view.entities());
        assertTrue(view.entities().isEmpty());
    }

    @Test
    void singleTierQueryDoesNotScanOtherTiers() {
        RecordingRepository repository = new RecordingRepository(List.of(
                new WeightedEntity("ENT-001", Tier.T1, 1.0d),
                new WeightedEntity("ENT-002", Tier.T2, 2.5d),
                new WeightedEntity("ENT-003", Tier.T3, 5.0d)));
        WeightReadModelService service = new WeightReadModelService(repository);

        service.viewForTier(Tier.T2);

        assertEquals(1, repository.calls(),
                "a single-tier query must hit the repository exactly once");
    }

    @Test
    void unknownTierIsRejected() {
        WeightReadModelService service = new WeightReadModelService(
                new RecordingRepository(List.of()));

        UnknownTierException error = assertThrows(UnknownTierException.class,
                () -> service.viewForTier("T9"));

        assertEquals("T9", error.requestedTier());
    }

    @Test
    void blankTierIsRejected() {
        WeightReadModelService service = new WeightReadModelService(
                new RecordingRepository(List.of()));

        assertThrows(UnknownTierException.class, () -> service.viewForTier("  "));
    }

    @Test
    void tierNamesAreCaseInsensitiveOnTheWire() {
        WeightReadModelService service = new WeightReadModelService(
                new RecordingRepository(List.of(new WeightedEntity("ENT-001", Tier.T3, 5.0d))));

        TierWeightView view = service.viewForTier("t3");

        assertEquals(Tier.T3, view.tier());
        assertEquals(1, view.entities().size());
    }

    @Test
    void tierBaseWeightsAndCeilingsMatchTheContract() {
        assertEquals(1.0d, Tier.T1.baseWeight(), 0.0d);
        assertEquals(1.5d, Tier.T1.ceiling(), 0.0d);
        assertEquals(2.5d, Tier.T2.baseWeight(), 0.0d);
        assertEquals(4.0d, Tier.T2.ceiling(), 0.0d);
        assertEquals(5.0d, Tier.T3.baseWeight(), 0.0d);
        assertEquals(8.0d, Tier.T3.ceiling(), 0.0d);
    }

    private static List<String> ids(TierWeightView view) {
        List<String> ids = new ArrayList<>();
        for (WeightedEntity entity : view.entities()) {
            ids.add(entity.entityId());
        }
        return ids;
    }
}
