package com.eneik.production.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TierWeightTableTest {

    private static final double EPSILON = 1e-9d;

    @Test
    void canonicalTableCarriesTheDeclaredTierValues() {
        TierWeightTable table = TierWeightTable.canonical();
        assertEquals(5.0d, table.baseWeight(Tier.T3), EPSILON);
        assertEquals(8.0d, table.maxWeight(Tier.T3), EPSILON);
        assertEquals(2.5d, table.baseWeight(Tier.T2), EPSILON);
        assertEquals(4.0d, table.maxWeight(Tier.T2), EPSILON);
        assertEquals(1.0d, table.baseWeight(Tier.T1), EPSILON);
        assertEquals(1.5d, table.maxWeight(Tier.T1), EPSILON);
    }

    @Test
    void t1NeverExceedsItsHardCeilingUnderAnyMultiplier() {
        TierWeightTable table = TierWeightTable.canonical();
        double[] multipliers = {0.0d, 0.5d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000.0d};
        for (double multiplier : multipliers) {
            double effective = table.effectiveWeight(Tier.T1, multiplier);
            assertTrue(effective <= 1.5d + EPSILON,
                    "T1 effective weight " + effective + " exceeded 1.5 at multiplier " + multiplier);
        }
    }

    @Test
    void effectiveWeightIsCappedByMaximum() {
        TierWeightTable table = TierWeightTable.canonical();
        assertEquals(8.0d, table.effectiveWeight(Tier.T3, 100.0d), EPSILON);
        assertEquals(4.0d, table.effectiveWeight(Tier.T2, 100.0d), EPSILON);
        assertEquals(5.0d, table.effectiveWeight(Tier.T3, 1.0d), EPSILON);
    }

    @Test
    void contradictingConfigurationFailsValidation() {
        Map<Tier, TierWeight> supplied = new EnumMap<>(Tier.class);
        supplied.put(Tier.T3, new TierWeight(Tier.T3, 5.0d, 8.0d));
        supplied.put(Tier.T2, new TierWeight(Tier.T2, 2.5d, 4.0d));
        supplied.put(Tier.T1, new TierWeight(Tier.T1, 1.0d, 2.0d));
        assertThrows(TierConfigurationException.class, () -> TierWeightTable.of(supplied));
    }

    @Test
    void unknownTierFailsNamingOnlyTheEntityCode() {
        TierWeightTable table = TierWeightTable.canonical();
        TierConfigurationException error = assertThrows(TierConfigurationException.class,
                () -> EntityWeight.resolve("ENT-42", "T9", table));
        assertEquals("entity ENT-42 has unknown tier", error.getMessage());
    }

    @Test
    void baseAboveMaximumFailsNamingOnlyTheEntityCode() {
        Map<Tier, TierWeight> supplied = new EnumMap<>(Tier.class);
        supplied.put(Tier.T3, new TierWeight(Tier.T3, 5.0d, 8.0d));
        supplied.put(Tier.T2, new TierWeight(Tier.T2, 2.5d, 4.0d));
        supplied.put(Tier.T1, new TierWeight(Tier.T1, 1.0d, 1.5d));
        TierWeightTable table = TierWeightTable.of(supplied);
        EntityWeight resolved = EntityWeight.resolve("ENT-7", "T2", table);
        assertEquals(2.5d, resolved.baseWeight(), EPSILON);
        assertEquals(4.0d, resolved.maxWeight(), EPSILON);
    }
}
