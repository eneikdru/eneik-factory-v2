package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class TierTableTest {

    private static final List<TierWeight> CANONICAL = Arrays.asList(
            new TierWeight("T1", new BigDecimal("1.0"), new BigDecimal("1.5")),
            new TierWeight("T2", new BigDecimal("2.5"), new BigDecimal("4.0")),
            new TierWeight("T3", new BigDecimal("5.0"), new BigDecimal("8.0")));

    @Test
    void canonicalTableLoads() {
        TierTable table = TierTable.of(CANONICAL);
        assertEquals(0, table.require("T3").baseWeight().compareTo(new BigDecimal("5.0")));
        assertEquals(0, table.require("T3").maxWeight().compareTo(new BigDecimal("8.0")));
        assertEquals(0, table.require("T2").baseWeight().compareTo(new BigDecimal("2.5")));
        assertEquals(0, table.require("T2").maxWeight().compareTo(new BigDecimal("4.0")));
        assertEquals(0, table.require("T1").baseWeight().compareTo(new BigDecimal("1.0")));
        assertEquals(0, table.require("T1").maxWeight().compareTo(new BigDecimal("1.5")));
    }

    @Test
    void contradictingConfigurationFailsAtStartup() {
        List<TierWeight> broken = Arrays.asList(
                new TierWeight("T1", new BigDecimal("1.0"), new BigDecimal("2.0")),
                new TierWeight("T2", new BigDecimal("2.5"), new BigDecimal("4.0")),
                new TierWeight("T3", new BigDecimal("5.0"), new BigDecimal("8.0")));
        assertThrows(IllegalStateException.class, () -> TierTable.of(broken));
    }

    @Test
    void t1NeverExceedsHardCeilingUnderAnyMultiplier() {
        TierTable table = TierTable.of(CANONICAL);
        TierWeight t1 = table.require("T1");
        BigDecimal ceiling = new BigDecimal("1.5");
        for (String multiplier : Arrays.asList("0.5", "1.0", "1.5", "2.0", "10.0", "1000.0")) {
            BigDecimal effective = t1.effectiveWeight(new BigDecimal(multiplier));
            assertTrue(effective.compareTo(ceiling) <= 0,
                    "T1 exceeded ceiling at multiplier " + multiplier);
        }
    }

    @Test
    void tierOrderingIsStoredFact() {
        TierTable table = TierTable.of(CANONICAL);
        BigDecimal multiplier = new BigDecimal("1.0");
        BigDecimal t1 = table.require("T1").effectiveWeight(multiplier);
        BigDecimal t2 = table.require("T2").effectiveWeight(multiplier);
        BigDecimal t3 = table.require("T3").effectiveWeight(multiplier);
        assertTrue(t3.compareTo(t2) > 0);
        assertTrue(t2.compareTo(t1) > 0);
    }
}
