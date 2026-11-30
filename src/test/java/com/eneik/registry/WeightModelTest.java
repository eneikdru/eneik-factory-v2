package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class WeightModelTest {

    private static List<WeightTier> canonicalTiers() {
        return List.of(
                new WeightTier("T1", new BigDecimal("1.000"), new BigDecimal("1.500")),
                new WeightTier("T2", new BigDecimal("2.500"), new BigDecimal("4.000")),
                new WeightTier("T3", new BigDecimal("5.000"), new BigDecimal("8.000")));
    }

    @Test
    void everyEntityCarriesTierBaseAndMaxFromTierTable() {
        WeightModel model = WeightModel.load(
                canonicalTiers(),
                List.of(new EntityTierRow("E-ALPHA", "T3"), new EntityTierRow("E-BETA", "T1")));

        EntityWeight alpha = model.entity("E-ALPHA");
        assertEquals("T3", alpha.tier().code());
        assertEquals(0, alpha.tier().baseWeight().compareTo(new BigDecimal("5.000")));
        assertEquals(0, alpha.tier().maxWeight().compareTo(new BigDecimal("8.000")));

        EntityWeight beta = model.entity("E-BETA");
        assertEquals("T1", beta.tier().code());
        assertEquals(0, beta.tier().baseWeight().compareTo(new BigDecimal("1.000")));
        assertEquals(0, beta.tier().maxWeight().compareTo(new BigDecimal("1.500")));
    }

    @Test
    void t1NeverExceedsItsCeilingUnderAnyMultiplier() {
        WeightTier t1 = canonicalTiers().get(0);
        BigDecimal ceiling = new BigDecimal("1.500");
        for (String m : List.of("0.5", "1", "1.5", "2", "10", "1000")) {
            BigDecimal effective = t1.effectiveWeight(new BigDecimal(m));
            assertTrue(effective.compareTo(ceiling) <= 0,
                    "T1 exceeded ceiling at multiplier " + m + ": " + effective);
        }
    }

    @Test
    void tierOrderingIsStoredFact() {
        WeightModel model = WeightModel.load(canonicalTiers(), List.of());
        assertTrue(model.tier("T3").baseWeight().compareTo(model.tier("T2").baseWeight()) > 0);
        assertTrue(model.tier("T2").baseWeight().compareTo(model.tier("T1").baseWeight()) > 0);
    }

    @Test
    void contradictoryTierConfigurationFailsValidation() {
        List<WeightTier> bad = List.of(
                new WeightTier("T1", new BigDecimal("1.000"), new BigDecimal("1.500")),
                new WeightTier("T2", new BigDecimal("2.500"), new BigDecimal("4.000")),
                new WeightTier("T3", new BigDecimal("5.000"), new BigDecimal("4.000")));
        WeightModelValidationException ex = assertThrows(WeightModelValidationException.class,
                () -> WeightModel.load(bad, List.of()));
        assertEquals("T3", ex.entityCode());
    }

    @Test
    void unknownTierFailsNamingEntityCodeOnly() {
        WeightModelValidationException ex = assertThrows(WeightModelValidationException.class,
                () -> WeightModel.load(canonicalTiers(), List.of(new EntityTierRow("E-GHOST", "T9"))));
        assertEquals("E-GHOST", ex.entityCode());
        assertTrue(ex.getMessage().contains("E-GHOST"));
    }

    @Test
    void baseAboveMaxFailsNamingEntityCodeOnly() {
        List<WeightTier> bad = List.of(new WeightTier("T1", new BigDecimal("2.000"), new BigDecimal("1.500")));
        WeightModelValidationException ex = assertThrows(WeightModelValidationException.class,
                () -> WeightModel.load(bad, List.of()));
        assertEquals("T1", ex.entityCode());
    }
}
