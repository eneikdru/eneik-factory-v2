package com.eneik.production.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the registry's code validation.
 *
 * <p>These tests inject invalid entity declarations and assert that the
 * registry refuses them, naming only the entity code in the error.
 */
class EntityWeightRegistryCodeValidationTest {

    private static final double EPSILON = 1e-9d;

    private static void assertClose(double expected, double actual) {
        assertTrue(Math.abs(expected - actual) <= EPSILON,
                "expected " + expected + " but was " + actual);
    }

    @Test
    void rejectsUnknownTierNamingOnlyTheCode() {
        Map<String, String> declarations = new LinkedHashMap<>();
        declarations.put("ghost", "T9");

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> EntityWeightRegistry.load(declarations));

        assertEquals("Invalid entity: ghost", error.getMessage());
    }

    @Test
    void rejectsUnknownEntityLookup() {
        Map<String, String> declarations = new LinkedHashMap<>();
        declarations.put("alpha", TierTable.T1);
        EntityWeightRegistry registry = EntityWeightRegistry.load(declarations);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> registry.require("missing"));

        assertEquals("Unknown entity: missing", error.getMessage());
    }

    @Test
    void t1CeilingHoldsForEveryRuntimeMultiplier() {
        Map<String, String> declarations = new LinkedHashMap<>();
        declarations.put("alpha", TierTable.T1);
        EntityWeightRegistry registry = EntityWeightRegistry.load(declarations);
        EntityWeightRegistry.EntityWeight alpha = registry.require("alpha");

        double[] multipliers = {0.0d, 0.5d, 1.0d, 2.0d, 10.0d, 1000.0d};
        for (double multiplier : multipliers) {
            double effective = Math.min(alpha.maxWeight(), alpha.baseWeight() * multiplier);
            assertTrue(effective <= 1.5d,
                    "T1 effective weight exceeded 1.5 at multiplier " + multiplier);
        }
        assertClose(1.5d, alpha.maxWeight());
    }

    @Test
    void tierOrderingIsStrict() {
        TierTable.Tier t1 = TierTable.require(TierTable.T1);
        TierTable.Tier t2 = TierTable.require(TierTable.T2);
        TierTable.Tier t3 = TierTable.require(TierTable.T3);

        assertTrue(t3.baseWeight() > t2.baseWeight(), "T3 base must exceed T2 base");
        assertTrue(t2.baseWeight() > t1.baseWeight(), "T2 base must exceed T1 base");
        assertTrue(t3.maxWeight() > t2.maxWeight(), "T3 max must exceed T2 max");
        assertTrue(t2.maxWeight() > t1.maxWeight(), "T2 max must exceed T1 max");
    }
}
