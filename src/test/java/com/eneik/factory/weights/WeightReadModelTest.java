package com.eneik.factory.weights;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WeightReadModelTest {

    @Test
    void groupsByTierAndSortsByEffectiveWeightDescending() {
        WeightReadModel model = WeightReadModel.from(List.of(
                new WeightedEntity("ENT-001", Tier.T1, 1.2d),
                new WeightedEntity("ENT-002", Tier.T1, 1.4d),
                new WeightedEntity("ENT-003", Tier.T2, 3.0d),
                new WeightedEntity("ENT-004", Tier.T3, 7.0d),
                new WeightedEntity("ENT-005", Tier.T3, 6.0d)));

        List<WeightedEntity> t1 = model.entitiesFor(Tier.T1);
        assertEquals(2, t1.size());
        assertEquals("ENT-002", t1.get(0).entityId());
        assertEquals("ENT-001", t1.get(1).entityId());

        List<WeightedEntity> t3 = model.entitiesFor(Tier.T3);
        assertEquals("ENT-004", t3.get(0).entityId());
        assertEquals("ENT-005", t3.get(1).entityId());
    }

    @Test
    void emptyTierReturnsEmptyCollection() {
        WeightReadModel model = WeightReadModel.from(List.of(
                new WeightedEntity("ENT-001", Tier.T1, 1.0d)));

        assertTrue(model.entitiesFor(Tier.T2).isEmpty());
        assertTrue(model.entitiesFor(Tier.T3).isEmpty());
    }

    @Test
    void effectiveWeightIsClampedIntoTheTierBand() {
        WeightedEntity belowFloor = new WeightedEntity("ENT-010", Tier.T3, 1.0d);
        WeightedEntity aboveCeiling = new WeightedEntity("ENT-011", Tier.T1, 9.0d);

        assertEquals(5.0d, belowFloor.effectiveWeight(), 1e-9);
        assertEquals(1.5d, aboveCeiling.effectiveWeight(), 1e-9);
    }

    @Test
    void allTiersEchoesEveryTierEvenWhenEmpty() {
        WeightReadModel model = WeightReadModel.from(List.of());
        Map<Tier, List<WeightedEntity>> all = model.allTiers();

        assertEquals(3, all.size());
        assertTrue(all.get(Tier.T1).isEmpty());
        assertTrue(all.get(Tier.T2).isEmpty());
        assertTrue(all.get(Tier.T3).isEmpty());
    }
}
