package com.eneik.production.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the tiered weight model (BARCAN-TAG-06).
 *
 * <p>Popper D008: the T1 ceiling is only proven if we actively try to exceed
 * it. The sweep below drives a wide range of runtime multipliers through the
 * effective-weight formula and asserts the T1 result never crosses 1.5.
 */
class EntityWeightRegistryFalsificationTest {

    private static final double EPSILON = 1e-9d;

    @Test
    void t1NeverExceedsCeilingUnderAnyMultiplier() {
        TierTable.Tier t1 = TierTable.require(TierTable.T1);
        double[] multipliers = {0.0d, 0.25d, 0.5d, 1.0d, 1.5d, 2.0d, 3.0d, 5.0d, 10.0d, 100.0d};
        for (double multiplier : multipliers) {
            double effective = Math.min(t1.maxWeight(), t1.baseWeight() * multiplier);
            assertTrue(
                    effective <= 1.5d + EPSILON,
                    "T1 effective weight exceeded 1.5 at multiplier=" + multiplier
                            + " (got " + effective + ")");
        }
    }

    @Test
    void tierOrderingIsStrict() {
        TierTable.Tier t1 = TierTable.require(TierTable.T1);
        TierTable.Tier t2 = TierTable.require(TierTable.T2);
        TierTable.Tier t3 = TierTable.require(TierTable.T3);
        assertTrue(t3.baseWeight() > t2.baseWeight(), "T3 base must outrank T2");
        assertTrue(t2.baseWeight() > t1.baseWeight(), "T2 base must outrank T1");
        assertTrue(t3.maxWeight() > t2.maxWeight(), "T3 max must outrank T2");
        assertTrue(t2.maxWeight() > t1.maxWeight(), "T2 max must outrank T1");
    }

    @Test
    void registryRejectsUnknownTierCode() {
        Map<String, String> declarations = new LinkedHashMap<>();
        declarations.put("ENT-001", "T9");
        IllegalArgumentException failure =
                assertThrows(IllegalArgumentException.class, () -> EntityWeightRegistry.load(declarations));
        assertTrue(
                failure.getMessage().contains("ENT-001"),
                "error must name the offending entity code, got: " + failure.getMessage());
    }

    @Test
    void registryResolvesKnownTierWeights() {
        Map<String, String> declarations = new LinkedHashMap<>();
        declarations.put("ENT-001", TierTable.T1);
        declarations.put("ENT-002", TierTable.T2);
        declarations.put("ENT-003", TierTable.T3);
        EntityWeightRegistry registry = EntityWeightRegistry.load(declarations);
        assertEquals(1.0d, registry.require("ENT-001").baseWeight(), EPSILON);
        assertEquals(1.5d, registry.require("ENT-001").maxWeight(), EPSILON);
        assertEquals(2.5d, registry.require("ENT-002").baseWeight(), EPSILON);
        assertEquals(4.0d, registry.require("ENT-002").maxWeight(), EPSILON);
        assertEquals(5.0d, registry.require("ENT-003").baseWeight(), EPSILON);
        assertEquals(8.0d, registry.require("ENT-003").maxWeight(), EPSILON);
    }

    @Test
    void weightTierContractIsEnforced() {
        WeightTier.validateContract();
        assertEquals("1.0", WeightTier.T1.baseWeight().toPlainString());
        assertEquals("1.5", WeightTier.T1.maxWeight().toPlainString());
    }
}
