package com.eneik.registry.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;

class TierWeightTableTest {

    private static final double EPSILON = 1e-9d;

    @Test
    void canonicalTableCarriesTheDeclaredTierWeights() {
        TierWeightTable table = TierWeightTable.CANONICAL;
        assertEquals(5.0d, table.baseWeight(WeightTier.T3), EPSILON);
        assertEquals(8.0d, table.maxWeight(WeightTier.T3), EPSILON);
        assertEquals(2.5d, table.baseWeight(WeightTier.T2), EPSILON);
        assertEquals(4.0d, table.maxWeight(WeightTier.T2), EPSILON);
        assertEquals(1.0d, table.baseWeight(WeightTier.T1), EPSILON);
        assertEquals(1.5d, table.maxWeight(WeightTier.T1), EPSILON);
    }

    @Test
    void tiersAreStrictlyOrdered() {
        TierWeightTable table = TierWeightTable.CANONICAL;
        assertTrue(table.baseWeight(WeightTier.T3) > table.baseWeight(WeightTier.T2));
        assertTrue(table.baseWeight(WeightTier.T2) > table.baseWeight(WeightTier.T1));
        assertTrue(table.maxWeight(WeightTier.T3) > table.maxWeight(WeightTier.T2));
        assertTrue(table.maxWeight(WeightTier.T2) > table.maxWeight(WeightTier.T1));
    }

    @Test
    void t1NeverExceedsItsHardCeiling() {
        TierWeightTable table = TierWeightTable.CANONICAL;
        assertTrue(table.maxWeight(WeightTier.T1) <= 1.5d);
    }

    @Test
    void contradictoryConfigurationFailsValidation() {
        Map<WeightTier, TierWeight> contradictory = Map.of(
                WeightTier.T1, new TierWeight(WeightTier.T1, 1.0d, 1.5d),
                WeightTier.T2, new TierWeight(WeightTier.T2, 2.5d, 4.0d),
                WeightTier.T3, new TierWeight(WeightTier.T3, 9.0d, 8.0d));
        assertThrows(WeightModelException.class, () -> new TierWeightTable(contradictory));
    }

    @Test
    void missingTierFailsValidation() {
        Map<WeightTier, TierWeight> incomplete = Map.of(
                WeightTier.T1, new TierWeight(WeightTier.T1, 1.0d, 1.5d),
                WeightTier.T2, new TierWeight(WeightTier.T2, 2.5d, 4.0d));
        assertThrows(WeightModelException.class, () -> new TierWeightTable(incomplete));
    }

    @Test
    void unknownTierCodeIsRejected() {
        assertThrows(WeightModelException.class, () -> WeightTier.fromCode("T4"));
    }
}
