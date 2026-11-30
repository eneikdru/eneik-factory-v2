package com.eneik.factory.weights;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class WeightReadModelServiceTest {

    private static WeightedEntity entity(String code, Tier tier, double weight) {
        return new WeightedEntity(code, tier, weight);
    }

    private static WeightedEntityRepository repositoryOf(List<WeightedEntity> entities) {
        return new WeightedEntityRepository() {
            @Override
            public Stream<WeightedEntity> streamByTier(Tier tier) {
                return entities.stream().filter(e -> e.tier() == tier);
            }

            @Override
            public Stream<WeightedEntity> streamAll() {
                return entities.stream();
            }
        };
    }

    @Test
    void groupsByTierAndSortsByEffectiveWeightDescending() {
        WeightReadModelService service = new WeightReadModelService(repositoryOf(List.of(
                entity("ENT-001", Tier.T1, 1.2),
                entity("ENT-002", Tier.T3, 7.5),
                entity("ENT-003", Tier.T3, 5.0),
                entity("ENT-004", Tier.T2, 3.0))));

        Map<Tier, TierWeightView> all = service.readAllTiers();

        assertEquals(List.of("ENT-002", "ENT-003"),
                all.get(Tier.T3).entities().stream().map(WeightedEntity::entityCode).toList());
        assertEquals(List.of("ENT-004"),
                all.get(Tier.T2).entities().stream().map(WeightedEntity::entityCode).toList());
        assertEquals(List.of("ENT-001"),
                all.get(Tier.T1).entities().stream().map(WeightedEntity::entityCode).toList());
    }

    @Test
    void emptyTierReturnsEmptyCollectionWithTierEchoed() {
        WeightReadModelService service = new WeightReadModelService(repositoryOf(List.of(
                entity("ENT-001", Tier.T1, 1.0))));

        TierWeightView view = service.readTier("T3");

        assertEquals(Tier.T3, view.tier());
        assertTrue(view.entities().isEmpty());
    }

    @Test
    void unknownTierIsContractError() {
        WeightReadModelService service = new WeightReadModelService(repositoryOf(List.of()));

        assertThrows(UnknownTierException.class, () -> service.readTier("T9"));
        assertThrows(UnknownTierException.class, () -> service.readTier(null));
        assertThrows(UnknownTierException.class, () -> service.readTier(""));
    }

    @Test
    void readTierStreamsOnlyThatTier() {
        WeightReadModelService service = new WeightReadModelService(repositoryOf(List.of(
                entity("ENT-001", Tier.T1, 1.0),
                entity("ENT-002", Tier.T3, 6.0))));

        TierWeightView view = service.readTier("T3");

        assertEquals(1, view.entities().size());
        assertEquals("ENT-002", view.entities().get(0).entityCode());
    }
}
