package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WeightTierTableTest {

    private static Map<String, WeightTierTable.WeightTier> canonical() {
        Map<String, WeightTierTable.WeightTier> tiers = new LinkedHashMap<>();
        tiers.put("T1", new WeightTierTable.WeightTier("T1", new BigDecimal("1.0"), new BigDecimal("1.5")));
        tiers.put("T2", new WeightTierTable.WeightTier("T2", new BigDecimal("2.5"), new BigDecimal("4.0")));
        tiers.put("T3", new WeightTierTable.WeightTier("T3", new BigDecimal("5.0"), new BigDecimal("8.0")));
        return tiers;
    }

    @Test
    void canonicalTableIsAccepted() {
        WeightTierTable table = WeightTierTable.of(canonical());
        assertEquals(0, table.require("T1").baseWeight().compareTo(new BigDecimal("1.0")));
        assertEquals(0, table.require("T1").maxWeight().compareTo(new BigDecimal("1.5")));
        assertEquals(0, table.require("T2").baseWeight().compareTo(new BigDecimal("2.5")));
        assertEquals(0, table.require("T2").maxWeight().compareTo(new BigDecimal("4.0")));
        assertEquals(0, table.require("T3").baseWeight().compareTo(new BigDecimal("5.0")));
        assertEquals(0, table.require("T3").maxWeight().compareTo(new BigDecimal("8.0")));
    }

    @Test
    void contradictingOrderingFailsValidation() {
        Map<String, WeightTierTable.WeightTier> tiers = canonical();
        tiers.put("T3", new WeightTierTable.WeightTier("T3", new BigDecimal("2.0"), new BigDecimal("8.0")));
        assertThrows(WeightModelException.class, () -> WeightTierTable.of(tiers));
    }

    @Test
    void missingTierFailsValidation() {
        Map<String, WeightTierTable.WeightTier> tiers = canonical();
        tiers.remove("T2");
        assertThrows(WeightModelException.class, () -> WeightTierTable.of(tiers));
    }

    @Test
    void unknownTierFailsValidation() {
        Map<String, WeightTierTable.WeightTier> tiers = canonical();
        tiers.put("T4", new WeightTierTable.WeightTier("T4", new BigDecimal("9.0"), new BigDecimal("10.0")));
        assertThrows(WeightModelException.class, () -> WeightTierTable.of(tiers));
    }

    @Test
    void entityWithUnknownTierNamesOnlyTheEntityCode() {
        WeightTierTable table = WeightTierTable.of(canonical());
        WeightModelException error = assertThrows(
                WeightModelException.class,
                () -> WeightedEntityRecord.resolve("ENT-042", "T9", table));
        assertTrue(error.getMessage().contains("ENT-042"));
        assertTrue(error.getMessage().contains("unknown tier"));
    }

    @Test
    void entityResolvesWeightsFromTheTierTable() {
        WeightTierTable table = WeightTierTable.of(canonical());
        WeightedEntityRecord entity = WeightedEntityRecord.resolve("ENT-001", "T3", table);
        assertEquals("T3", entity.tierCode());
        assertEquals(0, entity.baseWeight().compareTo(new BigDecimal("5.0")));
        assertEquals(0, entity.maxWeight().compareTo(new BigDecimal("8.0")));
    }
}
