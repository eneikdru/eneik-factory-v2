package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.production.registry.WeightedEntity;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the weighted entity registry.
 *
 * <p>These tests deliberately try to break the tier ceiling and the code
 * validation rather than only confirming the happy path. A T1 entity must
 * never exceed 1.5 under any runtime multiplier, and an unknown tier must be
 * rejected with a deterministic error naming only the entity code.
 */
class WeightedEntityFalsificationTest {

    @Test
    void t1NeverExceedsHardCeilingUnderAnyMultiplier() {
        WeightedEntity t1 = WeightedEntity.ingest("ENT-001", "T1");
        BigDecimal[] multipliers = {
                new BigDecimal("0"),
                new BigDecimal("0.5"),
                new BigDecimal("1"),
                new BigDecimal("1.5"),
                new BigDecimal("2"),
                new BigDecimal("10"),
                new BigDecimal("1000"),
                new BigDecimal("1000000")
        };
        for (BigDecimal multiplier : multipliers) {
            BigDecimal effective = t1.effectiveWeight(multiplier);
            assertTrue(effective.compareTo(new BigDecimal("1.5")) <= 0,
                    "T1 effective weight must never exceed 1.5, got " + effective
                            + " at multiplier " + multiplier);
        }
    }

    @Test
    void t2AndT3RespectTheirOwnCeilings() {
        WeightedEntity t2 = WeightedEntity.ingest("ENT-002", "T2");
        WeightedEntity t3 = WeightedEntity.ingest("ENT-003", "T3");
        BigDecimal huge = new BigDecimal("1000000");
        assertTrue(t2.effectiveWeight(huge).compareTo(new BigDecimal("4.0")) <= 0,
                "T2 must never exceed 4.0");
        assertTrue(t3.effectiveWeight(huge).compareTo(new BigDecimal("8.0")) <= 0,
                "T3 must never exceed 8.0");
    }

    @Test
    void effectiveWeightIsMinOfScaledAndMax() {
        WeightedEntity t1 = WeightedEntity.ingest("ENT-001", "T1");
        BigDecimal scaled = t1.baseWeight().multiply(new BigDecimal("0.5"));
        assertEquals(0, t1.effectiveWeight(new BigDecimal("0.5")).compareTo(scaled),
                "below the ceiling the effective weight is base * multiplier");
        assertEquals(0, t1.effectiveWeight(new BigDecimal("100")).compareTo(t1.maxWeight()),
                "above the ceiling the effective weight is clamped to max");
    }

    @Test
    void unknownTierIsRejectedNamingOnlyTheEntityCode() {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> WeightedEntity.ingest("ENT-999", "T9"));
        assertTrue(failure.getMessage().contains("ENT-999"),
                "error must name the entity code");
        assertTrue(failure.getMessage().contains("Unknown tier"),
                "error must state the failure class");
    }

    @Test
    void nullTierIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> WeightedEntity.ingest("ENT-001", null));
    }
}
