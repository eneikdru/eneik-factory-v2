package com.example.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class WeightTierRegistryTest {

    private static WeightTierRegistry canonical() {
        return WeightTierRegistry.load(List.of(
                new WeightTier("T1", new BigDecimal("1.00"), new BigDecimal("1.50")),
                new WeightTier("T2", new BigDecimal("2.50"), new BigDecimal("4.00")),
                new WeightTier("T3", new BigDecimal("5.00"), new BigDecimal("8.00"))));
    }

    @Test
    void canonicalTiersLoadAndOutrankEachOther() {
        WeightTierRegistry registry = canonical();
        assertEquals(0, registry.require("T3").baseWeight().compareTo(new BigDecimal("5.00")));
        assertEquals(0, registry.require("T3").maxWeight().compareTo(new BigDecimal("8.00")));
        assertEquals(0, registry.require("T2").baseWeight().compareTo(new BigDecimal("2.50")));
        assertEquals(0, registry.require("T2").maxWeight().compareTo(new BigDecimal("4.00")));
        assertEquals(0, registry.require("T1").baseWeight().compareTo(new BigDecimal("1.00")));
        assertEquals(0, registry.require("T1").maxWeight().compareTo(new BigDecimal("1.50")));
    }

    @Test
    void t1NeverExceedsItsCeilingUnderAnyMultiplier() {
        WeightTierRegistry registry = canonical();
        for (String m : new String[] {"0", "1", "1.5", "2", "10", "1000"}) {
            BigDecimal w = registry.effectiveWeight("E1", "T1", new BigDecimal(m));
            assertTrue(w.compareTo(new BigDecimal("1.50")) <= 0,
                    "T1 exceeded 1.5 at multiplier " + m);
        }
    }

    @Test
    void contradictoryTierTableFailsAtStartup() {
        assertThrows(IllegalStateException.class, () -> WeightTierRegistry.load(List.of(
                new WeightTier("T1", new BigDecimal("1.00"), new BigDecimal("1.50")),
                new WeightTier("T2", new BigDecimal("2.50"), new BigDecimal("4.00")),
                new WeightTier("T3", new BigDecimal("2.00"), new BigDecimal("3.00")))));
    }

    @Test
    void unknownTierNamesOnlyTheEntityCode() {
        WeightTierRegistry registry = canonical();
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> registry.effectiveWeight("ENT-42", "T9", BigDecimal.ONE));
        assertEquals("invalid weight metadata for entity: ENT-42", e.getMessage());
    }
}
