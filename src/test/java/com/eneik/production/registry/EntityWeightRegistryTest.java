package com.eneik.production.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Verifies the tiered weight metadata model: a single tier table is the only
 * source of tier base/max weights, every ingested entity carries its tier and
 * weights from that table, and invalid declarations fail deterministically
 * naming only the entity code.
 */
class EntityWeightRegistryTest {

    @Test
    void tierTableHoldsCanonicalValues() {
        WeightTier.validateContract();

        assertEquals(new BigDecimal("5.0"), WeightTier.T3.baseWeight());
        assertEquals(new BigDecimal("8.0"), WeightTier.T3.maxWeight());
        assertEquals(new BigDecimal("2.5"), WeightTier.T2.baseWeight());
        assertEquals(new BigDecimal("4.0"), WeightTier.T2.maxWeight());
        assertEquals(new BigDecimal("1.0"), WeightTier.T1.baseWeight());
        assertEquals(new BigDecimal("1.5"), WeightTier.T1.maxWeight());

        assertTrue(WeightTier.T3.baseWeight().compareTo(WeightTier.T2.baseWeight()) > 0);
        assertTrue(WeightTier.T2.baseWeight().compareTo(WeightTier.T1.baseWeight()) > 0);
    }

    @Test
    void everyEntityCarriesTierAndWeightsFromTierTable() {
        Map<String, String> declarations = new LinkedHashMap<>();
        declarations.put("ENT-001", "T3");
        declarations.put("ENT-008", "T2");
        declarations.put("ENT-015", "T1");

        EntityWeightRegistry registry = EntityWeightRegistry.load(declarations);

        EntityWeightRegistry.EntityWeight t3 = registry.require("ENT-001");
        assertEquals("T3", t3.tier());
        assertEquals(5.0d, t3.baseWeight());
        assertEquals(8.0d, t3.maxWeight());

        EntityWeightRegistry.EntityWeight t2 = registry.require("ENT-008");
        assertEquals("T2", t2.tier());
        assertEquals(2.5d, t2.baseWeight());
        assertEquals(4.0d, t2.maxWeight());

        EntityWeightRegistry.EntityWeight t1 = registry.require("ENT-015");
        assertEquals("T1", t1.tier());
        assertEquals(1.0d, t1.baseWeight());
        assertEquals(1.5d, t1.maxWeight());
    }

    @Test
    void unknownTierFailsNamingEntityCodeOnly() {
        Map<String, String> declarations = new LinkedHashMap<>();
        declarations.put("ENT-999", "T9");

        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class,
                () -> EntityWeightRegistry.load(declarations));
        assertEquals("Invalid entity: ENT-999", error.getMessage());
    }

    @Test
    void weightedEntityIngestRejectsUnknownTierNamingEntityCode() {
        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class,
                () -> WeightedEntity.ingest("ENT-042", "TX"));
        assertEquals("Unknown tier for entity ENT-042", error.getMessage());
    }

    @Test
    void weightedEntityIngestResolvesWeightsFromTierTable() {
        WeightedEntity entity = WeightedEntity.ingest("ENT-022", "T3");
        assertEquals(WeightTier.T3, entity.tier());
        assertEquals(new BigDecimal("5.0"), entity.baseWeight());
        assertEquals(new BigDecimal("8.0"), entity.maxWeight());
    }

    @Test
    void t1NeverExceedsHardCeilingUnderAnyMultiplier() {
        WeightedEntity t1 = WeightedEntity.ingest("ENT-015", "T1");
        BigDecimal ceiling = new BigDecimal("1.5");

        BigDecimal[] multipliers = {
                new BigDecimal("0.5"),
                new BigDecimal("1.0"),
                new BigDecimal("1.5"),
                new BigDecimal("2.0"),
                new BigDecimal("10.0"),
                new BigDecimal("1000.0")
        };
        for (BigDecimal multiplier : multipliers) {
            BigDecimal effective = t1.effectiveWeight(multiplier);
            assertTrue(effective.compareTo(ceiling) <= 0,
                    "T1 effective weight exceeded 1.5 at multiplier " + multiplier);
        }
    }

    @Test
    void effectiveWeightIsMinOfScaledAndMax() {
        WeightedEntity t2 = WeightedEntity.ingest("ENT-008", "T2");
        assertEquals(0, t2.effectiveWeight(new BigDecimal("1.0")).compareTo(new BigDecimal("2.5")));
        assertEquals(0, t2.effectiveWeight(new BigDecimal("10.0")).compareTo(new BigDecimal("4.0")));
    }
}
