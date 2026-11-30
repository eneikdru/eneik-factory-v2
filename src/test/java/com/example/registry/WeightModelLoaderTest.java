package com.example.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WeightModelLoaderTest {

    private static Map<String, BigDecimal[]> canonicalTiers() {
        Map<String, BigDecimal[]> tiers = new LinkedHashMap<>();
        tiers.put("T1", new BigDecimal[] { new BigDecimal("1.0"), new BigDecimal("1.5") });
        tiers.put("T2", new BigDecimal[] { new BigDecimal("2.5"), new BigDecimal("4.0") });
        tiers.put("T3", new BigDecimal[] { new BigDecimal("5.0"), new BigDecimal("8.0") });
        return tiers;
    }

    private static Map<String, String> entities() {
        Map<String, String> entities = new LinkedHashMap<>();
        entities.put("TASK", "T3");
        entities.put("WISHLIST", "T2");
        entities.put("NOTE", "T1");
        return entities;
    }

    @Test
    void loadsTierWeightsFromSingleTable() {
        WeightModelLoader.WeightModel model = WeightModelLoader.load(canonicalTiers(), entities());
        assertEquals(0, model.tiers().get("T3").baseWeight().compareTo(new BigDecimal("5.0")));
        assertEquals(0, model.tiers().get("T3").maxWeight().compareTo(new BigDecimal("8.0")));
        assertEquals(0, model.tiers().get("T2").baseWeight().compareTo(new BigDecimal("2.5")));
        assertEquals(0, model.tiers().get("T2").maxWeight().compareTo(new BigDecimal("4.0")));
        assertEquals(0, model.tiers().get("T1").baseWeight().compareTo(new BigDecimal("1.0")));
        assertEquals(0, model.tiers().get("T1").maxWeight().compareTo(new BigDecimal("1.5")));
    }

    @Test
    void t1NeverExceedsCeilingUnderAnyMultiplier() {
        WeightModelLoader.WeightModel model = WeightModelLoader.load(canonicalTiers(), entities());
        WeightTier t1 = model.tiers().get("T1");
        for (String multiplier : new String[] { "0", "1", "1.5", "2", "10", "1000" }) {
            BigDecimal effective = t1.effectiveWeight(new BigDecimal(multiplier));
            assertTrue(effective.compareTo(new BigDecimal("1.5")) <= 0,
                    "T1 exceeded ceiling at multiplier " + multiplier);
        }
    }

    @Test
    void contradictingTierConfigurationFailsAtStartup() {
        Map<String, BigDecimal[]> tiers = canonicalTiers();
        tiers.put("T1", new BigDecimal[] { new BigDecimal("1.0"), new BigDecimal("2.0") });
        WeightModelException ex = assertThrows(WeightModelException.class,
                () -> WeightModelLoader.load(tiers, entities()));
        assertEquals("T1", ex.subjectCode());
    }

    @Test
    void unknownTierFailsNamingEntityCodeOnly() {
        Map<String, String> entities = entities();
        entities.put("GHOST", "T9");
        WeightModelException ex = assertThrows(WeightModelException.class,
                () -> WeightModelLoader.load(canonicalTiers(), entities));
        assertEquals("GHOST", ex.subjectCode());
        assertTrue(ex.getMessage().contains("GHOST"));
    }

    @Test
    void baseAboveMaximumFailsNamingEntityCodeOnly() {
        Map<String, BigDecimal[]> tiers = canonicalTiers();
        Map<String, String> entities = entities();
        entities.put("BROKEN", "T1");
        WeightModelException ex = assertThrows(WeightModelException.class,
                () -> WeightModelLoader.load(tiers, entities));
        assertEquals("BROKEN", ex.subjectCode());
        assertTrue(ex.getMessage().contains("BROKEN"));
        assertFalse(ex.getMessage().contains("1.5"),
                "error message must not leak numeric tier constants");
    }

    @Test
    void entityBaseWeightNeverExceedsItsOwnMaximum() {
        WeightModelLoader.WeightModel model = WeightModelLoader.load(canonicalTiers(), entities());
        for (EntityWeight entity : model.entities().values()) {
            assertTrue(entity.baseWeight().compareTo(entity.maxWeight()) <= 0,
                    "entity " + entity.entityCode() + " has base weight above its maximum");
        }
    }
}
