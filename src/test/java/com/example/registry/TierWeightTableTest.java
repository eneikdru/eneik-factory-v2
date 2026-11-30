package com.example.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TierWeightTableTest {

    @Test
    void canonicalTierTableHasExpectedValues() {
        TierWeightTable table = TierWeightTable.canonical();
        assertEquals(5.0d, table.require("T3").baseWeight(), 0.0d);
        assertEquals(8.0d, table.require("T3").maxWeight(), 0.0d);
        assertEquals(2.5d, table.require("T2").baseWeight(), 0.0d);
        assertEquals(4.0d, table.require("T2").maxWeight(), 0.0d);
        assertEquals(1.0d, table.require("T1").baseWeight(), 0.0d);
        assertEquals(1.5d, table.require("T1").maxWeight(), 0.0d);
    }

    @Test
    void tierOrderingIsStrict() {
        TierWeightTable table = TierWeightTable.canonical();
        assertTrue(table.require("T3").baseWeight() > table.require("T2").baseWeight());
        assertTrue(table.require("T2").baseWeight() > table.require("T1").baseWeight());
        assertTrue(table.require("T3").maxWeight() > table.require("T2").maxWeight());
        assertTrue(table.require("T2").maxWeight() > table.require("T1").maxWeight());
    }

    @Test
    void contradictingConfigurationFailsValidation() {
        Map<String, TierWeight> supplied = new LinkedHashMap<>();
        supplied.put("T1", new TierWeight("T1", 1.0d, 1.5d));
        supplied.put("T2", new TierWeight("T2", 2.5d, 4.0d));
        supplied.put("T3", new TierWeight("T3", 5.0d, 9.0d));
        assertThrows(IllegalStateException.class, () -> TierWeightTable.validated(supplied));
    }

    @Test
    void matchingConfigurationPassesValidation() {
        TierWeightTable table = TierWeightTable.validated(TierWeightTable.canonical().asMap());
        assertEquals(1.5d, table.require("T1").maxWeight(), 0.0d);
    }
}
