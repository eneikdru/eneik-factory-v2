package com.eneik.factory.weights;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WeightReadModelServiceTest {

    @Test
    void viewForAllTiersGroupsByTierAndSortsByEffectiveWeightDescending() {
        WeightedEntityRepository repository = tier -> switch (tier) {
            case T1 -> List.of(
                    new WeightedEntity("ENT-003", Tier.T1, 1.0),
                    new WeightedEntity("ENT-001", Tier.T1, 1.5),
                    new WeightedEntity("ENT-002", Tier.T1, 1.5));
            case T2 -> List.of(
                    new WeightedEntity("ENT-010", Tier.T2, 2.5),
                    new WeightedEntity("ENT-011", Tier.T2, 3.8));
            case T3 -> List.of(
                    new WeightedEntity("ENT-020", Tier.T3, 5.0),
                    new WeightedEntity("ENT-021", Tier.T3, 7.5));
        };
        WeightReadModelService service = new WeightReadModelService(repository);

        Map<Tier, TierWeightView> result = service.viewForAllTiers();

        assertEquals(3, result.size());
        assertEquals(
                List.of("ENT-021", "ENT-020"),
                result.get(Tier.T3).entities().stream().map(WeightedEntity::entityId).toList());
        assertEquals(
                List.of("ENT-011", "ENT-010"),
                result.get(Tier.T2).entities().stream().map(WeightedEntity::entityId).toList());
        assertEquals(
                List.of("ENT-001", "ENT-002", "ENT-003"),
                result.get(Tier.T1).entities().stream().map(WeightedEntity::entityId).toList());
    }

    @Test
    void viewForTierReturnsEmptyListWithEchoedTierWhenTierHasNoEntities() {
        WeightReadModelService service = new WeightReadModelService(tier -> List.of());

        TierWeightView view = service.viewForTier("T2");

        assertEquals(Tier.T2, view.tier());
        assertTrue(view.entities().isEmpty());
    }

    @Test
    void viewForTierQueriesOnlyRequestedTier() {
        List<Tier> queriedTiers = new ArrayList<>();
        WeightedEntityRepository repository = tier -> {
            queriedTiers.add(tier);
            return List.of(new WeightedEntity("ENT-001", tier, 5.0));
        };
        WeightReadModelService service = new WeightReadModelService(repository);

        service.viewForTier("t3");

        assertEquals(List.of(Tier.T3), queriedTiers);
    }

    @Test
    void viewForTierThrowsUnknownTierExceptionForInvalidTier() {
        WeightReadModelService service = new WeightReadModelService(tier -> List.of());

        assertThrows(UnknownTierException.class, () -> service.viewForTier("T4"));
        assertThrows(UnknownTierException.class, () -> service.viewForTier(""));
        assertThrows(UnknownTierException.class, () -> service.viewForTier((String) null));
    }
}
