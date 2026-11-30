package com.example.inspector.weights;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TierWeightTableTest {

    private static final double EPSILON = 1e-9;

    private static Map<String, TierWeight> canonical() {
        Map<String, TierWeight> configured = new LinkedHashMap<>();
        configured.put(TierWeightTable.TIER_T3, new TierWeight(TierWeightTable.TIER_T3, 5.0, 8.0));
        configured.put(TierWeightTable.TIER_T2, new TierWeight(TierWeightTable.TIER_T2, 2.5, 4.0));
        configured.put(TierWeightTable.TIER_T1, new TierWeight(TierWeightTable.TIER_T1, 1.0, 1.5));
        return configured;
    }

    @Test
    void canonicalTableCarriesExpectedWeights() {
        TierWeightTable table = TierWeightTable.of(canonical());
        assertEquals(5.0, table.require("T3").baseWeight(), EPSILON);
        assertEquals(8.0, table.require("T3").maxWeight(), EPSILON);
        assertEquals(2.5, table.require("T2").baseWeight(), EPSILON);
        assertEquals(4.0, table.require("T2").maxWeight(), EPSILON);
        assertEquals(1.0, table.require("T1").baseWeight(), EPSILON);
        assertEquals(1.5, table.require("T1").maxWeight(), EPSILON);
    }

    @Test
    void t1NeverExceedsItsCeilingUnderAnyMultiplier() {
        TierWeightTable table = TierWeightTable.of(canonical());
        TierWeight t1 = table.require("T1");
        for (double multiplier = 0.1; multiplier <= 100.0; multiplier += 0.1) {
            assertTrue(t1.effectiveWeight(multiplier) <= 1.5 + EPSILON,
                    "T1 exceeded ceiling at multiplier " + multiplier);
        }
        assertEquals(1.5, t1.effectiveWeight(1000.0), EPSILON);
    }

    @Test
    void tierOrderingIsStoredNotAssumed() {
        TierWeightTable table = TierWeightTable.of(canonical());
        assertTrue(table.require("T3").baseWeight() > table.require("T2").baseWeight());
        assertTrue(table.require("T2").baseWeight() > table.require("T1").baseWeight());
    }

    @Test
    void contradictingConfigurationFailsValidation() {
        Map<String, TierWeight> configured = canonical();
        configured.put(TierWeightTable.TIER_T1, new TierWeight(TierWeightTable.TIER_T1, 2.0, 1.5));
        assertThrows(IllegalStateException.class, () -> TierWeightTable.of(configured));
    }

    @Test
    void missingTierFailsValidation() {
        Map<String, TierWeight> configured = canonical();
        configured.remove(TierWeightTable.TIER_T2);
        assertThrows(IllegalStateException.class, () -> TierWeightTable.of(configured));
    }

    @Test
    void unknownTierFailsValidation() {
        Map<String, TierWeight> configured = canonical();
        configured.put("T9", new TierWeight("T9", 1.0, 2.0));
        assertThrows(IllegalStateException.class, () -> TierWeightTable.of(configured));
    }

    @Test
    void entityWithUnknownTierFailsNamingEntityCodeOnly() {
        TierWeightTable table = TierWeightTable.of(canonical());
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> EntityWeight.resolve("ENT-42", "T9", table));
        assertEquals("entity ENT-42: unknown tier", error.getMessage());
    }

    @Test
    void entityResolvesWeightsFromSingleTable() {
        TierWeightTable table = TierWeightTable.of(canonical());
        EntityWeight entity = EntityWeight.resolve("ENT-1", "T2", table);
        assertEquals("T2", entity.tier());
        assertEquals(2.5, entity.baseWeight(), EPSILON);
        assertEquals(4.0, entity.maxWeight(), EPSILON);
        assertEquals(4.0, entity.effectiveWeight(10.0), EPSILON);
    }
}
