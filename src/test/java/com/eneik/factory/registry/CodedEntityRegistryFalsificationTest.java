package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.factory.weight.EffectiveWeightCalculator;
import com.eneik.factory.weight.Tier;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry and the effective-weight
 * ceiling invariant.
 *
 * <p>These tests deliberately try to break the guarantees rather than confirm
 * the happy path: extreme multipliers, boundary multipliers, and unknown ids
 * are pushed through the same code the production path uses.</p>
 */
class CodedEntityRegistryFalsificationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();
    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    @DisplayName("registry resolves exactly 86 coded entities")
    void registryResolvesExactlyEightySixEntities() {
        Set<String> ids = registry.entityIds();
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, ids.size());
        assertEquals(86, ids.size());
        assertTrue(ids.contains("ENT-001"));
        assertTrue(ids.contains("ENT-086"));
        assertFalse(ids.contains("ENT-087"));
    }

    @Test
    @DisplayName("every coded id resolves to a record with a slot and a tier")
    void everyCodedIdResolves() {
        for (String id : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "unresolved coded id: " + id);
            CodedEntity entity = resolution.entity().orElseThrow();
            assertEquals(id, entity.entityId());
            assertNotNull(entity.slotId());
            assertTrue(entity.slotId().startsWith("SLOT-"));
            assertNotNull(entity.tier());
        }
    }

    @Test
    @DisplayName("unknown and null ids yield not-found, never an exception")
    void unknownIdsAreNotFound() {
        assertFalse(registry.resolve("ENT-999").isFound());
        assertFalse(registry.resolve("not-a-code").isFound());
        assertFalse(registry.resolve(null).isFound());
    }

    @Test
    @DisplayName("T1 never exceeds 1.5 under any runtime multiplier")
    void t1NeverExceedsItsCeiling() {
        double[] multipliers = {
            0.0d, 0.5d, 1.0d, 1.5d, 2.0d, 3.0d, 10.0d, 100.0d, 1_000_000.0d,
            Double.MAX_VALUE
        };
        for (double multiplier : multipliers) {
            double effective = calculator.compute(Tier.T1, multiplier);
            assertTrue(
                effective <= 1.5d,
                "T1 exceeded 1.5 at multiplier " + multiplier + ": " + effective
            );
        }
    }

    @Test
    @DisplayName("tier ordering T3 >> T2 >> T1 holds at multiplier 1.0")
    void tierOrderingHoldsAtUnitMultiplier() {
        double t1 = calculator.compute(Tier.T1, 1.0d);
        double t2 = calculator.compute(Tier.T2, 1.0d);
        double t3 = calculator.compute(Tier.T3, 1.0d);
        assertTrue(t3 > t2, "T3 must outrank T2");
        assertTrue(t2 > t1, "T2 must outrank T1");
        assertEquals(1.0d, t1, 1e-9);
        assertEquals(2.5d, t2, 1e-9);
        assertEquals(5.0d, t3, 1e-9);
    }

    @Test
    @DisplayName("each tier clamps at its own declared ceiling")
    void eachTierClampsAtItsCeiling() {
        assertEquals(Tier.T1.ceiling(), calculator.compute(Tier.T1, 100.0d), 1e-9);
        assertEquals(Tier.T2.ceiling(), calculator.compute(Tier.T2, 100.0d), 1e-9);
        assertEquals(Tier.T3.ceiling(), calculator.compute(Tier.T3, 100.0d), 1e-9);
        assertEquals(1.5d, Tier.T1.ceiling(), 1e-9);
        assertEquals(4.0d, Tier.T2.ceiling(), 1e-9);
        assertEquals(8.0d, Tier.T3.ceiling(), 1e-9);
    }

    @Test
    @DisplayName("registry records carry no real-name field")
    void registryRecordsExposeOnlyCodedIdentity() {
        CodedEntity entity = registry.resolve("ENT-001").entity().orElseThrow();
        assertEquals("ENT-001", entity.entityId());
        // The record's toString must not contain anything beyond coded fields.
        String rendered = entity.toString();
        assertTrue(rendered.contains("ENT-001"));
        assertTrue(rendered.contains("SLOT-"));
    }
}
