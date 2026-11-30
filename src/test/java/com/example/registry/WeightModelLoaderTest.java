package com.example.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WeightModelLoaderTest {

    private static WeightTier t3() {
        return new WeightTier("T3", new BigDecimal("5.0"), new BigDecimal("8.0"));
    }

    private static WeightTier t2() {
        return new WeightTier("T2", new BigDecimal("2.5"), new BigDecimal("4.0"));
    }

    private static WeightTier t1() {
        return new WeightTier("T1", new BigDecimal("1.0"), new BigDecimal("1.5"));
    }

    private static WeightModelRepository repo(List<WeightTier> tiers, List<EntityWeightRow> rows) {
        return new WeightModelRepository() {
            @Override
            public List<WeightTier> loadTiers() {
                return tiers;
            }

            @Override
            public List<EntityWeightRow> loadEntityWeights() {
                return rows;
            }
        };
    }

    @Test
    void loadsEveryEntityWithItsTierFromTheSingleTierTable() {
        WeightModelRepository repository = repo(
                List.of(t3(), t2(), t1()),
                List.of(
                        new EntityWeightRow("E-ALPHA", "T3", new BigDecimal("5.0"), new BigDecimal("8.0")),
                        new EntityWeightRow("E-BETA", "T2", new BigDecimal("2.5"), new BigDecimal("4.0")),
                        new EntityWeightRow("E-GAMMA", "T1", new BigDecimal("1.0"), new BigDecimal("1.5"))));

        Map<String, WeightTier> model = new WeightModelLoader(repository).load();

        assertEquals(3, model.size());
        assertEquals("T3", model.get("E-ALPHA").tierCode());
        assertEquals("T2", model.get("E-BETA").tierCode());
        assertEquals("T1", model.get("E-GAMMA").tierCode());
    }

    @Test
    void t1NeverExceedsItsHardCeilingUnderAnyMultiplier() {
        WeightTier t1 = t1();
        for (String multiplier : List.of("0", "1", "1.5", "2", "100", "1000000")) {
            BigDecimal effective = t1.effectiveWeight(new BigDecimal(multiplier));
            assertTrue(effective.compareTo(new BigDecimal("1.5")) <= 0,
                    "T1 exceeded 1.5 at multiplier " + multiplier);
        }
    }

    @Test
    void tierTableContradictingCanonicalValuesFailsValidation() {
        WeightModelRepository repository = repo(
                List.of(t3(), t2(), new WeightTier("T1", new BigDecimal("1.0"), new BigDecimal("9.0"))),
                List.of());

        WeightModelValidationException error = assertThrows(
                WeightModelValidationException.class,
                () -> new WeightModelLoader(repository).load());
        assertEquals("T1", error.entityCode());
    }

    @Test
    void unknownTierFailsNamingTheEntityCodeOnly() {
        WeightModelRepository repository = repo(
                List.of(t3(), t2(), t1()),
                List.of(new EntityWeightRow("E-ORPHAN", "T9", new BigDecimal("1.0"), new BigDecimal("1.5"))));

        WeightModelValidationException error = assertThrows(
                WeightModelValidationException.class,
                () -> new WeightModelLoader(repository).load());
        assertEquals("E-ORPHAN", error.entityCode());
        assertTrue(error.getMessage().contains("E-ORPHAN"));
    }

    @Test
    void baseWeightAboveOwnMaximumFailsNamingTheEntityCodeOnly() {
        WeightModelRepository repository = repo(
                List.of(t3(), t2(), t1()),
                List.of(new EntityWeightRow("E-INVERTED", "T2", new BigDecimal("4.0"), new BigDecimal("2.5"))));

        WeightModelValidationException error = assertThrows(
                WeightModelValidationException.class,
                () -> new WeightModelLoader(repository).load());
        assertEquals("E-INVERTED", error.entityCode());
    }
}
