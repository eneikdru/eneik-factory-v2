package com.eneik.production.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Focused verification of the tiered weight metadata model.
 *
 * <p>Proves that tier base/max weights are a stored fact sourced from exactly
 * one table, that ingestion carries tier + base + max per entity, that invalid
 * entities fail deterministically naming only the entity code, and that T1 can
 * never exceed its 1.5 hard ceiling under any runtime multiplier.
 */
class EntityWeightRegistryTest {

    @Test
    void tierTableHoldsCanonicalValues() {
        WeightTier.validateContract();

        assertTier(WeightTier.T3, "5.0", "8.0");
        assertTier(WeightTier.T2, "2.5", "4.0");
        assertTier(WeightTier.T1, "1.0", "1.5");
    }

    @Test
    void tierOrderingIsAStoredFact() {
        assertTrue(WeightTier.T3.baseWeight().compareTo(WeightTier.T2.baseWeight()) > 0);
        assertTrue(WeightTier.T2.baseWeight().compareTo(WeightTier.T1.baseWeight()) > 0);
        assertTrue(WeightTier.T3.maxWeight().compareTo(WeightTier.T2.maxWeight()) > 0);
        assertTrue(WeightTier.T2.maxWeight().compareTo(WeightTier.T1.maxWeight()) > 0);
    }

    @Test
    void everyEntityCarriesTierBaseAndMaxFromTheSingleTable() {
        Map<String, String> declarations = new LinkedHashMap<>();
        declarations.put("ENT-001", "T3");
        declarations.put("ENT-008", "T2");
        declarations.put("ENT-015", "T1");

        EntityWeightRegistry registry = EntityWeightRegistry.load(declarations);

        EntityWeightRegistry.EntityWeight t3 = registry.require("ENT-001");
        assertEquals("T3", t3.tier());
        assertEquals(0, new BigDecimal("5.0").compareTo(BigDecimal.valueOf(t3.baseWeight())));
        assertEquals(0, new BigDecimal("8.0").compareTo(BigDecimal.valueOf(t3.maxWeight())));

        EntityWeightRegistry.EntityWeight t2 = registry.require("ENT-008");
        assertEquals("T2", t2.tier());
        assertEquals(0, new BigDecimal("2.5").compareTo(BigDecimal.valueOf(t2.baseWeight())));
        assertEquals(0, new BigDecimal("4.0").compareTo(BigDecimal.valueOf(t2.maxWeight())));

        EntityWeightRegistry.EntityWeight t1 = registry.require("ENT-015");
        assertEquals("T1", t1.tier());
        assertEquals(0, new BigDecimal("1.0").compareTo(BigDecimal.valueOf(t1.baseWeight())));
        assertEquals(0, new BigDecimal("1.5").compareTo(BigDecimal.valueOf(t1.maxWeight())));
    }

    @Test
    void unknownTierFailsNamingOnlyTheEntityCode() {
        Map<String, String> declarations = new LinkedHashMap<>();
        declarations.put("ENT-999", "T9");

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> EntityWeightRegistry.load(declarations));
        assertEquals("Invalid entity: ENT-999", error.getMessage());
    }

    @Test
    void unknownTierOnIngestFailsNamingOnlyTheEntityCode() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> WeightedEntity.ingest("ENT-999", "T9"));
        assertEquals("Unknown tier for entity ENT-999", error.getMessage());
    }

    @Test
    void ingestedEntityCarriesTierBaseAndMax() {
        WeightedEntity entity = WeightedEntity.ingest("ENT-001", "T3");

        assertEquals("ENT-001", entity.code());
        assertEquals(WeightTier.T3, entity.tier());
        assertEquals(0, new BigDecimal("5.0").compareTo(entity.baseWeight()));
        assertEquals(0, new BigDecimal("8.0").compareTo(entity.maxWeight()));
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

        assertEquals(0, new BigDecimal("2.5").compareTo(t2.effectiveWeight(new BigDecimal("1.0"))));
        assertEquals(0, new BigDecimal("4.0").compareTo(t2.effectiveWeight(new BigDecimal("2.0"))));
    }

    private static void assertTier(WeightTier tier, String expectedBase, String expectedMax) {
        assertEquals(0, new BigDecimal(expectedBase).compareTo(tier.baseWeight()),
                "base weight mismatch for " + tier.code());
        assertEquals(0, new BigDecimal(expectedMax).compareTo(tier.maxWeight()),
                "max weight mismatch for " + tier.code());
    }
}
