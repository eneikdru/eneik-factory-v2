package com.eneik.production.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the T1 hard ceiling.
 *
 * <p>The acceptance criterion states that T1 must never exceed 1.5 under any
 * runtime multiplier. These tests push extreme multipliers through the real
 * {@link WeightedEntity#effectiveWeight(BigDecimal)} path and assert the
 * ceiling holds. Comparison uses {@link BigDecimal#compareTo} so no floating
 * point or JSON numeric coercion can mask a violation.
 */
class WeightedEntityCeilingTest {

    private static final BigDecimal T1_MAX = new BigDecimal("1.5");

    @Test
    void t1NeverExceedsCeilingUnderAnyMultiplier() {
        WeightedEntity entity = WeightedEntity.ingest("ENT-001", "T1");
        BigDecimal[] multipliers = {
                new BigDecimal("0"),
                new BigDecimal("0.5"),
                new BigDecimal("1"),
                new BigDecimal("1.5"),
                new BigDecimal("2"),
                new BigDecimal("10"),
                new BigDecimal("1000"),
                new BigDecimal("1000000"),
                new BigDecimal("1E+30")
        };
        for (BigDecimal multiplier : multipliers) {
            BigDecimal effective = entity.effectiveWeight(multiplier);
            assertTrue(effective.compareTo(T1_MAX) <= 0,
                    "T1 effective weight " + effective + " exceeded ceiling 1.5 at multiplier " + multiplier);
        }
    }

    @Test
    void t1CeilingIsReachedButNotExceeded() {
        WeightedEntity entity = WeightedEntity.ingest("ENT-001", "T1");
        BigDecimal effective = entity.effectiveWeight(new BigDecimal("2"));
        assertEquals(0, effective.compareTo(T1_MAX),
                "T1 at multiplier 2 must clamp exactly to 1.5");
    }

    @Test
    void t3OutranksT2OutranksT1() {
        BigDecimal t1 = WeightedEntity.ingest("ENT-001", "T1").baseWeight();
        BigDecimal t2 = WeightedEntity.ingest("ENT-002", "T2").baseWeight();
        BigDecimal t3 = WeightedEntity.ingest("ENT-003", "T3").baseWeight();
        assertTrue(t3.compareTo(t2) > 0, "T3 base must exceed T2 base");
        assertTrue(t2.compareTo(t1) > 0, "T2 base must exceed T1 base");
    }
}
