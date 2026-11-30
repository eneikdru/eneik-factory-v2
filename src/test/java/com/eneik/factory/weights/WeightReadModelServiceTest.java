package com.eneik.factory.weights;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class WeightReadModelServiceTest {

    private static WeightedEntity entity(String code, Tier tier, double weight) {
        return new WeightedEntity(code, tier, weight);
    }

    @Test
    void groupsByTierAndSortsByEffectiveWeightDescending() {
        Map<Tier, List<WeightedEntity>> store = Map.of(
                Tier.T1, List.of(entity("ENT-001", Tier.T1, 1.0),
                        entity("ENT-002", Tier.T1, 1.5)),
                Tier.T2, List.of(entity("ENT-010", Tier.T2, 2.5),
                        entity("ENT-011", Tier.T2, 4.0)),
                Tier.T3, List.of(entity("ENT-020", Tier.T3, 5.0),
                        entity("ENT-021", Tier.T3, 8.0)));

        WeightReadModelService service = new WeightReadModelService(tier -> store.getOrDefault(tier, List.of()).stream());

        List<TierWeightView> views = service.readAllTiers();

        assertEquals(3, views.size());
        for (TierWeightView view : views) {
            List<Double> weights = view.entities().stream().map(WeightedEntity::effectiveWeight).toList();
            List<Double> sorted = new ArrayList<>(weights);
            sorted.sort((a, b) -> Double.compare(b, a));
            assertEquals(sorted, weights, "tier " + view.tier() + " must be sorted descending");
        }
        assertEquals(Tier.T3, views.get(2).tier());
        assertEquals("ENT-021", views.get(2).entities().get(0).entityCode());
    }

    @Test
    void emptyTierIsEchoedWithEmptyCollection() {
        WeightReadModelService service = new WeightReadModelService(tier -> Stream.empty());

        TierWeightView view = service.readTier("T2");

        assertEquals(Tier.T2, view.tier());
        assertTrue(view.entities().isEmpty());
    }

    @Test
    void unknownTierIsRejectedWithContractError() {
        WeightReadModelService service = new WeightReadModelService(tier -> Stream.empty());

        UnknownTierException ex = assertThrows(UnknownTierException.class, () -> service.readTier("T9"));
        assertEquals("T9", ex.tierCode());
    }

    @Test
    void readModelDoesNotLoadFullHistory() {
        AtomicInteger streamCalls = new AtomicInteger();
        WeightReadModelService service = new WeightReadModelService(tier -> {
            streamCalls.incrementAndGet();
            return Stream.of(entity("ENT-100", tier, 1.0));
        });

        service.readTier("T1");

        assertEquals(1, streamCalls.get(), "read model must issue exactly one per-tier stream, not a full-history scan");
    }
}
