package com.eneik.production.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class EntityWeightRegistryTest {

    private static final double EPSILON = 1e-9d;

    private static void assertClose(double expected, double actual) {
        assertTrue(Math.abs(expected - actual) <= EPSILON,
                "expected " + expected + " but was " + actual);
    }

    @Test
    void tierTableCarriesCanonicalValues() {
        TierTable.Tier t1 = TierTable.require(TierTable.T1);
        TierTable.Tier t2 = TierTable.require(TierTable.T2);
        TierTable.Tier t3 = TierTable.require(TierTable.T3);

        assertClose(1.0d, t1.baseWeight());
        assertClose(1.5d, t1.maxWeight());
        assertClose(2.5d, t2.baseWeight());
        assertClose(4.0d, t2.maxWeight());
        assertClose(5.0d, t3.baseWeight());
        assertClose(8.0d, t3.maxWeight());
    }

    @Test
    void everyEntityCarriesTierBaseAndMaxFromSingleTable() {
        Map<String, String> declarations = new LinkedHashMap<>();
        declarations.put("alpha", TierTable.T1);
        declarations.put("beta", TierTable.T2);
        declarations.put("gamma", TierTable.T3);

        EntityWeightRegistry registry = EntityWeightRegistry.load(declarations);

        EntityWeightRegistry.EntityWeight alpha = registry.require("alpha");
        assertEquals(TierTable.T1, alpha.tier());
        assertClose(1.0d, alpha.baseWeight());
        assertClose(1.5d, alpha.maxWeight());

        EntityWeightRegistry.EntityWeight beta = registry.require("beta");
        assertEquals(TierTable.T2, beta.tier());
        assertClose(2.5d, beta.baseWeight());
        assertClose(4.0d, beta.maxWeight());

        EntityWeightRegistry.EntityWeight gamma = registry.require("gamma");
        assertEquals(TierTable.T3, gamma.tier());
        assertClose(5.0d, gamma.baseWeight());
        assertClose(8.0d, gamma.maxWeight());
    }

    @Test
    void unknownTierFailsNamingEntityCodeOnly() {
        Map<String, String> declarations = new LinkedHashMap<>();
        declarations.put("mystery", "T9");

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> EntityWeightRegistry.load(declarations));
        assertEquals("Invalid entity: mystery", error.getMessage());
    }

    @Test
    void t1NeverExceedsHardCeiling() {
        Map<String, String> declarations = new LinkedHashMap<>();
        declarations.put("alpha", TierTable.T1);

        EntityWeightRegistry registry = EntityWeightRegistry.load(declarations);
        EntityWeightRegistry.EntityWeight alpha = registry.require("alpha");

        assertTrue(alpha.maxWeight() <= 1.5d,
                "T1 max weight must never exceed 1.5");
    }
}
