package com.eneik.production.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class EntityWeightTierTableTest {

    private static EntityWeightTierTable canonicalTable() {
        return EntityWeightTierTable.load(List.of(
                new EntityWeightTier("T1", new BigDecimal("1.0"), new BigDecimal("1.5")),
                new EntityWeightTier("T2", new BigDecimal("2.5"), new BigDecimal("4.0")),
                new EntityWeightTier("T3", new BigDecimal("5.0"), new BigDecimal("8.0"))));
    }

    @Test
    void canonicalTierValuesAreAccepted() {
        EntityWeightTierTable table = canonicalTable();
        assertEquals(0, table.require("T3").baseWeight().compareTo(new BigDecimal("5.0")));
        assertEquals(0, table.require("T3").maxWeight().compareTo(new BigDecimal("8.0")));
        assertEquals(0, table.require("T2").baseWeight().compareTo(new BigDecimal("2.5")));
        assertEquals(0, table.require("T2").maxWeight().compareTo(new BigDecimal("4.0")));
        assertEquals(0, table.require("T1").baseWeight().compareTo(new BigDecimal("1.0")));
        assertEquals(0, table.require("T1").maxWeight().compareTo(new BigDecimal("1.5")));
    }

    @Test
    void contradictingConfigurationFailsAtStartup() {
        assertThrows(IllegalStateException.class, () -> EntityWeightTierTable.load(List.of(
                new EntityWeightTier("T1", new BigDecimal("1.0"), new BigDecimal("9.0")),
                new EntityWeightTier("T2", new BigDecimal("2.5"), new BigDecimal("4.0")),
                new EntityWeightTier("T3", new BigDecimal("5.0"), new BigDecimal("8.0")))));
    }

    @Test
    void missingTierFailsAtStartup() {
        assertThrows(IllegalStateException.class, () -> EntityWeightTierTable.load(List.of(
                new EntityWeightTier("T1", new BigDecimal("1.0"), new BigDecimal("1.5")),
                new EntityWeightTier("T2", new BigDecimal("2.5"), new BigDecimal("4.0")))));
    }

    @Test
    void unknownTierFailsNamingEntityCodeOnly() {
        EntityWeightTierTable table = canonicalTable();
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> WeightedEntity.resolve("ENT-42", "T9", table));
        assertEquals("Invalid weight metadata for entity: ENT-42", error.getMessage());
    }

    @Test
    void t1NeverExceedsHardCeilingUnderAnyMultiplier() {
        EntityWeightTierTable table = canonicalTable();
        WeightedEntity t1 = WeightedEntity.resolve("ENT-1", "T1", table);
        for (String multiplier : List.of("0.5", "1.0", "1.5", "10.0", "1000.0")) {
            BigDecimal effective = t1.effectiveWeight(new BigDecimal(multiplier));
            assertTrue(effective.compareTo(new BigDecimal("1.5")) <= 0,
                    "T1 exceeded ceiling at multiplier " + multiplier);
        }
    }

    @Test
    void tierOrderingIsStoredFact() {
        EntityWeightTierTable table = canonicalTable();
        BigDecimal t1 = WeightedEntity.resolve("ENT-1", "T1", table)
                .effectiveWeight(new BigDecimal("1000.0"));
        BigDecimal t2 = WeightedEntity.resolve("ENT-2", "T2", table)
                .effectiveWeight(new BigDecimal("1000.0"));
        BigDecimal t3 = WeightedEntity.resolve("ENT-3", "T3", table)
                .effectiveWeight(new BigDecimal("1000.0"));
        assertTrue(t3.compareTo(t2) > 0);
        assertTrue(t2.compareTo(t1) > 0);
    }
}
