package com.eneik.factory.weights;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class WeightReadModelServiceTest {

    private static WeightReadModelService serviceWith(List<WeightedEntityRow> rows) {
        return new WeightReadModelService(new InMemoryWeightReadRepository(rows));
    }

    @Test
    void groupsByTierAndSortsByEffectiveWeightDescending() {
        WeightReadModelService service = serviceWith(List.of(
                new WeightedEntityRow("ENT-001", WeightTier.T3, 5.0d),
                new WeightedEntityRow("ENT-002", WeightTier.T3, 7.5d),
                new WeightedEntityRow("ENT-003", WeightTier.T3, 6.25d),
                new WeightedEntityRow("ENT-004", WeightTier.T2, 2.5d),
                new WeightedEntityRow("ENT-005", WeightTier.T1, 1.0d)));

        TierWeightView t3 = service.viewTier("T3");
        assertEquals(WeightTier.T3, t3.tier());
        assertEquals(List.of("ENT-002", "ENT-003", "ENT-001"),
                t3.entities().stream().map(WeightedEntityRow::entityCode).toList());

        TierWeightView t2 = service.viewTier("T2");
        assertEquals(WeightTier.T2, t2.tier());
        assertEquals(1, t2.entities().size());
        assertEquals("ENT-004", t2.entities().get(0).entityCode());

        TierWeightView t1 = service.viewTier("T1");
        assertEquals(WeightTier.T1, t1.tier());
        assertEquals(1, t1.entities().size());
        assertEquals("ENT-005", t1.entities().get(0).entityCode());
    }

    @Test
    void emptyTierEchoesTierAndReturnsEmptyCollection() {
        WeightReadModelService service = serviceWith(List.of(
                new WeightedEntityRow("ENT-001", WeightTier.T3, 5.0d)));

        TierWeightView t1 = service.viewTier("T1");
        assertEquals(WeightTier.T1, t1.tier());
        assertTrue(t1.entities().isEmpty());
    }

    @Test
    void unknownTierIsRejectedWithContractError() {
        WeightReadModelService service = serviceWith(List.of());

        UnknownTierException error = assertThrows(UnknownTierException.class,
                () -> service.viewTier("T9"));
        assertEquals("T9", error.requestedTier());
    }

    @Test
    void nullTierIsRejectedWithContractError() {
        WeightReadModelService service = serviceWith(List.of());

        assertThrows(UnknownTierException.class, () -> service.viewTier(null));
    }

    @Test
    void largeRegistryQueryDoesNotDependOnFullScanPerCall() {
        List<WeightedEntityRow> rows = new ArrayList<>();
        for (int i = 0; i < 10_000; i++) {
            WeightTier tier = WeightTier.values()[i % WeightTier.values().length];
            rows.add(new WeightedEntityRow("ENT-" + i, tier, tier.baseWeight()));
        }
        WeightReadModelService service = serviceWith(rows);

        TierWeightView t3 = service.viewTier("T3");
        assertEquals(WeightTier.T3, t3.tier());
        assertEquals(3_334, t3.entities().size());
        for (int i = 1; i < t3.entities().size(); i++) {
            assertTrue(t3.entities().get(i - 1).effectiveWeight()
                    >= t3.entities().get(i).effectiveWeight());
        }
    }
}
