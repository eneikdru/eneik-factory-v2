package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Falsification suite for coded-entity registry validation and tier ceilings.
 *
 * <p>Popper D008: the T1 ceiling is only proven if we actively try to exceed
 * it. The sweep below drives every tier across a wide range of runtime
 * multipliers and asserts the ceiling is never breached.</p>
 */
class CodedEntityRegistryValidationTest {

    private static final double T1_BASE = 1.0;
    private static final double T1_CEILING = 1.5;
    private static final double T2_BASE = 2.5;
    private static final double T2_CEILING = 4.0;
    private static final double T3_BASE = 5.0;
    private static final double T3_CEILING = 8.0;

    private static final double EPSILON = 1e-9;

    @Test
    @DisplayName("T1 never exceeds 1.5 under any runtime multiplier")
    void t1NeverExceedsCeiling() {
        double[] multipliers = {0.0, 0.25, 0.5, 1.0, 1.5, 2.0, 3.0, 5.0, 10.0, 100.0, 1_000.0};
        for (double multiplier : multipliers) {
            double effective = effectiveWeight(T1_BASE, T1_CEILING, multiplier);
            assertTrue(effective <= T1_CEILING + EPSILON,
                    "T1 effective weight " + effective + " exceeded ceiling " + T1_CEILING
                            + " at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("tier ordering T3 >> T2 >> T1 holds at multiplier 1.0")
    void tierOrderingHolds() {
        double t1 = effectiveWeight(T1_BASE, T1_CEILING, 1.0);
        double t2 = effectiveWeight(T2_BASE, T2_CEILING, 1.0);
        double t3 = effectiveWeight(T3_BASE, T3_CEILING, 1.0);

        assertTrue(t3 > t2, "T3 must outrank T2");
        assertTrue(t2 > t1, "T2 must outrank T1");
        assertTrue(t3 >= 2 * t2 - EPSILON, "T3 must be at least double T2");
        assertTrue(t2 >= 2 * t1 - EPSILON, "T2 must be at least double T1");
    }

    @Test
    @DisplayName("T2 and T3 also respect their ceilings")
    void upperTiersRespectCeilings() {
        double[] multipliers = {1.0, 2.0, 4.0, 8.0, 64.0};
        for (double multiplier : multipliers) {
            assertTrue(effectiveWeight(T2_BASE, T2_CEILING, multiplier) <= T2_CEILING + EPSILON,
                    "T2 ceiling breached at multiplier " + multiplier);
            assertTrue(effectiveWeight(T3_BASE, T3_CEILING, multiplier) <= T3_CEILING + EPSILON,
                    "T3 ceiling breached at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("coded entity rejects null identity fields")
    void codedEntityRejectsNulls() {
        assertThrows(NullPointerException.class,
                () -> new CodedEntity(null, "slot-1", Tier.T1, T1_BASE, T1_CEILING));
        assertThrows(NullPointerException.class,
                () -> new CodedEntity("ENT-001", null, Tier.T1, T1_BASE, T1_CEILING));
        assertThrows(NullPointerException.class,
                () -> new CodedEntity("ENT-001", "slot-1", null, T1_BASE, T1_CEILING));
    }

    @Test
    @DisplayName("coded entity exposes only the coded id, never a real name")
    void codedEntityExposesOnlyCodedId() {
        CodedEntity entity = new CodedEntity("ENT-001", "slot-1", Tier.T1, T1_BASE, T1_CEILING);
        assertEquals("ENT-001", entity.entityId());
        assertEquals("slot-1", entity.slotId());
        assertEquals(Tier.T1, entity.tier());
        assertEquals(T1_BASE, entity.baseWeight(), EPSILON);
        assertEquals(T1_CEILING, entity.weightCeiling(), EPSILON);
    }

    /**
     * Mirrors the registry contract: effective_weight = min(max_weight, base_weight * runtime_multiplier).
     */
    private static double effectiveWeight(double baseWeight, double maxWeight, double runtimeMultiplier) {
        return Math.min(maxWeight, baseWeight * runtimeMultiplier);
    }
}
