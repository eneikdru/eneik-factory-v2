package com.eneik.production.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class WeightedEntityRegistryTest {

    @Test
    void tierTableMatchesContract() {
        WeightTier.validateContract();
        assertEquals(new BigDecimal("5.0"), WeightTier.T3.baseWeight());
        assertEquals(new BigDecimal("8.0"), WeightTier.T3.maxWeight());
        assertEquals(new BigDecimal("2.5"), WeightTier.T2.baseWeight());
        assertEquals(new BigDecimal("4.0"), WeightTier.T2.maxWeight());
        assertEquals(new BigDecimal("1.0"), WeightTier.T1.baseWeight());
        assertEquals(new BigDecimal("1.5"), WeightTier.T1.maxWeight());
    }

    @Test
    void t3OutranksT2OutranksT1() {
        assertTrue(WeightTier.T3.baseWeight().compareTo(WeightTier.T2.baseWeight()) > 0);
        assertTrue(WeightTier.T2.baseWeight().compareTo(WeightTier.T1.baseWeight()) > 0);
    }

    @Test
    void t1NeverExceedsHardCeilingUnderAnyMultiplier() {
        WeightedEntity entity = WeightedEntity.ingest("E-T1", "T1");
        BigDecimal ceiling = new BigDecimal("1.5");
        for (String multiplier : new String[] {"0.5", "1.0", "1.5", "2.0", "10.0", "1000.0"}) {
            BigDecimal effective = entity.effectiveWeight(new BigDecimal(multiplier));
            assertTrue(effective.compareTo(ceiling) <= 0,
                    "T1 exceeded ceiling at multiplier " + multiplier + ": " + effective);
        }
    }

    @Test
    void unknownTierFailsNamingEntityCodeOnly() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> WeightedEntity.ingest("E-UNKNOWN", "T9"));
        assertTrue(ex.getMessage().contains("E-UNKNOWN"));
        assertTrue(!ex.getMessage().contains("T9"));
    }

    @Test
    void entityCarriesTierBaseAndMaxFromSingleTable() {
        WeightedEntity entity = WeightedEntity.ingest("E-T2", "T2");
        assertEquals(WeightTier.T2, entity.tier());
        assertEquals(WeightTier.T2.baseWeight(), entity.baseWeight());
        assertEquals(WeightTier.T2.maxWeight(), entity.maxWeight());
    }
}
