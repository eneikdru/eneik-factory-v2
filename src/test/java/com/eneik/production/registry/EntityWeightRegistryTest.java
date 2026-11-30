package com.eneik.production.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for {@link EntityWeightRegistry} code validation.
 *
 * <p>Each test tries to make the registry accept a malformed catalogue. A
 * registry that only accepts well-formed input is not proven correct by a
 * happy-path test; it is proven by refusing the malformed ones.
 */
class EntityWeightRegistryTest {

    @Test
    void loadsValidCatalogueAndResolvesTierWeights() {
        Map<String, String> declarations = new LinkedHashMap<>();
        declarations.put("TASK", TierTable.T3);
        declarations.put("WISHLIST", TierTable.T2);
        declarations.put("NOTE", TierTable.T1);

        EntityWeightRegistry registry = EntityWeightRegistry.load(declarations);

        assertEquals(3, registry.entities().size());
        assertEquals(5.0d, registry.require("TASK").baseWeight(), 0.0d);
        assertEquals(8.0d, registry.require("TASK").maxWeight(), 0.0d);
        assertEquals(2.5d, registry.require("WISHLIST").baseWeight(), 0.0d);
        assertEquals(4.0d, registry.require("WISHLIST").maxWeight(), 0.0d);
        assertEquals(1.0d, registry.require("NOTE").baseWeight(), 0.0d);
        assertEquals(1.5d, registry.require("NOTE").maxWeight(), 0.0d);
    }

    @Test
    void rejectsUnknownTierCode() {
        Map<String, String> declarations = new LinkedHashMap<>();
        declarations.put("TASK", "T9");

        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class,
                () -> EntityWeightRegistry.load(declarations));

        assertTrue(error.getMessage().contains("TASK"),
                "validation error must name the offending entity code");
    }

    @Test
    void rejectsUnknownEntityLookup() {
        Map<String, String> declarations = new LinkedHashMap<>();
        declarations.put("TASK", TierTable.T3);
        EntityWeightRegistry registry = EntityWeightRegistry.load(declarations);

        assertThrows(IllegalArgumentException.class, () -> registry.require("MISSING"));
    }

    @Test
    void tierTableMatchesCanonicalValues() {
        TierTable.Tier t1 = TierTable.require(TierTable.T1);
        TierTable.Tier t2 = TierTable.require(TierTable.T2);
        TierTable.Tier t3 = TierTable.require(TierTable.T3);

        assertEquals(1.0d, t1.baseWeight(), 0.0d);
        assertEquals(1.5d, t1.maxWeight(), 0.0d);
        assertEquals(2.5d, t2.baseWeight(), 0.0d);
        assertEquals(4.0d, t2.maxWeight(), 0.0d);
        assertEquals(5.0d, t3.baseWeight(), 0.0d);
        assertEquals(8.0d, t3.maxWeight(), 0.0d);
    }

    @Test
    void t1HardCeilingIsNeverExceededByAnyTierTableEntry() {
        TierTable.Tier t1 = TierTable.require(TierTable.T1);
        assertTrue(t1.maxWeight() <= 1.5d,
                "T1 hard ceiling must never exceed 1.5");
        for (TierTable.Tier tier : TierTable.tiers().values()) {
            assertTrue(tier.baseWeight() <= tier.maxWeight(),
                    "base weight must not exceed max weight for tier " + tier.code());
        }
    }
}
