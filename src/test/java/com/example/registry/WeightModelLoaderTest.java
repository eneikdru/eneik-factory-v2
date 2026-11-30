package com.example.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class WeightModelLoaderTest {

    private static final List<TierWeight> TIERS = List.of(
            new TierWeight("T1", new BigDecimal("1.000"), new BigDecimal("1.500")),
            new TierWeight("T2", new BigDecimal("2.500"), new BigDecimal("4.000")),
            new TierWeight("T3", new BigDecimal("5.000"), new BigDecimal("8.000")));

    private static WeightModelLoader loader() {
        return new WeightModelLoader(TIERS);
    }

    @Test
    void everyEntityCarriesTierAndWeightsFromTheTierTable() {
        List<WeightModelLoader.RawEntity> raw = List.of(
                new WeightModelLoader.RawEntity("alpha", "T1", null, null),
                new WeightModelLoader.RawEntity("beta", "T2", null, null),
                new WeightModelLoader.RawEntity("gamma", "T3", null, null));

        List<EntityWeight> loaded = loader().loadEntities(raw);

        assertEquals(3, loaded.size());
        assertEquals(new BigDecimal("1.000"), loaded.get(0).baseWeight());
        assertEquals(new BigDecimal("1.500"), loaded.get(0).maxWeight());
        assertEquals(new BigDecimal("2.500"), loaded.get(1).baseWeight());
        assertEquals(new BigDecimal("4.000"), loaded.get(1).maxWeight());
        assertEquals(new BigDecimal("5.000"), loaded.get(2).baseWeight());
        assertEquals(new BigDecimal("8.000"), loaded.get(2).maxWeight());
    }

    @Test
    void tierTableContradictingExpectedValuesFailsValidation() {
        WeightModelLoader bad = new WeightModelLoader(List.of(
                new TierWeight("T1", new BigDecimal("1.000"), new BigDecimal("9.000")),
                new TierWeight("T2", new BigDecimal("2.500"), new BigDecimal("4.000")),
                new TierWeight("T3", new BigDecimal("5.000"), new BigDecimal("8.000"))));

        WeightModelException error = assertThrows(WeightModelException.class,
                () -> bad.validateTierTable(TIERS));
        assertTrue(error.getMessage().contains("T1"));
    }

    @Test
    void matchingTierTablePassesValidation() {
        loader().validateTierTable(TIERS);
    }

    @Test
    void unknownTierFailsNamingTheEntityCodeOnly() {
        List<WeightModelLoader.RawEntity> raw = List.of(
                new WeightModelLoader.RawEntity("delta", "T9", null, null));

        WeightModelException error = assertThrows(WeightModelException.class,
                () -> loader().loadEntities(raw));
        assertEquals("entity delta has an unknown tier", error.getMessage());
    }

    @Test
    void baseWeightAboveOwnMaximumFailsNamingTheEntityCodeOnly() {
        List<WeightModelLoader.RawEntity> raw = List.of(
                new WeightModelLoader.RawEntity("epsilon", "T2", new BigDecimal("5.000"), new BigDecimal("4.000")));

        WeightModelException error = assertThrows(WeightModelException.class,
                () -> loader().loadEntities(raw));
        assertEquals("entity epsilon has base weight above its maximum", error.getMessage());
    }

    @Test
    void t1NeverExceedsItsCeilingUnderAnyMultiplier() {
        EntityWeight t1 = loader()
                .loadEntities(List.of(new WeightModelLoader.RawEntity("alpha", "T1", null, null)))
                .get(0);

        for (String multiplier : List.of("0.000", "0.500", "1.000", "1.500", "2.000", "100.000")) {
            BigDecimal effective = t1.effectiveWeight(new BigDecimal(multiplier));
            assertTrue(effective.compareTo(new BigDecimal("1.500")) <= 0,
                    "T1 exceeded 1.5 at multiplier " + multiplier);
        }
    }

    @Test
    void loadingIsIdempotent() {
        List<WeightModelLoader.RawEntity> raw = List.of(
                new WeightModelLoader.RawEntity("alpha", "T1", null, null),
                new WeightModelLoader.RawEntity("gamma", "T3", null, null));

        assertEquals(loader().loadEntities(raw), loader().loadEntities(raw));
    }
}
