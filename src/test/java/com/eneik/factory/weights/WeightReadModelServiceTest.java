package com.eneik.factory.weights;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class WeightReadModelServiceTest {

    private static final class InMemoryRepository implements WeightedEntityRepository {
        private final List<WeightedEntity> stored = new ArrayList<>();

        void add(WeightedEntity entity) {
            stored.add(entity);
        }

        @Override
        public List<WeightedEntity> findByTier(Tier tier) {
            return stored.stream().filter(e -> e.getTier() == tier).toList();
        }
    }

    @Test
    void groupsByTierAndSortsByEffectiveWeightDescending() {
        InMemoryRepository repository = new InMemoryRepository();
        repository.add(new WeightedEntity("ENT-001", Tier.T3, 5.0));
        repository.add(new WeightedEntity("ENT-002", Tier.T3, 8.0));
        repository.add(new WeightedEntity("ENT-003", Tier.T3, 6.5));
        repository.add(new WeightedEntity("ENT-004", Tier.T1, 1.0));

        WeightReadModelService service = new WeightReadModelService(repository);
        TierWeightView view = service.readTier("T3");

        assertEquals(Tier.T3, view.getTier());
        assertEquals(3, view.getEntities().size());
        assertEquals("ENT-002", view.getEntities().get(0).getEntityCode());
        assertEquals("ENT-003", view.getEntities().get(1).getEntityCode());
        assertEquals("ENT-001", view.getEntities().get(2).getEntityCode());
    }

    @Test
    void emptyTierReturnsEmptyCollectionWithTierEchoed() {
        InMemoryRepository repository = new InMemoryRepository();
        repository.add(new WeightedEntity("ENT-001", Tier.T3, 5.0));

        WeightReadModelService service = new WeightReadModelService(repository);
        TierWeightView view = service.readTier("T2");

        assertEquals(Tier.T2, view.getTier());
        assertTrue(view.getEntities().isEmpty());
    }

    @Test
    void unknownTierIsRejected() {
        WeightReadModelService service = new WeightReadModelService(new InMemoryRepository());

        assertThrows(UnknownTierException.class, () -> service.readTier("T9"));
        assertThrows(UnknownTierException.class, () -> service.readTier(""));
        assertThrows(UnknownTierException.class, () -> service.readTier(null));
    }

    @Test
    void tierCodeIsCaseInsensitive() {
        InMemoryRepository repository = new InMemoryRepository();
        repository.add(new WeightedEntity("ENT-001", Tier.T1, 1.0));

        WeightReadModelService service = new WeightReadModelService(repository);
        TierWeightView view = service.readTier("t1");

        assertEquals(Tier.T1, view.getTier());
        assertEquals(1, view.getEntities().size());
    }
}
