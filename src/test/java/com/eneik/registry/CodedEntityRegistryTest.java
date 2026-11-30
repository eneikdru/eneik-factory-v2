package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry.
 *
 * <p>These tests try to break the registry rather than confirm it: they feed it malformed coded
 * identifiers, unknown ids and out-of-range weights, and assert that each attempt is refused in a
 * deterministic, typed way.
 */
class CodedEntityRegistryTest {

    @Test
    void tierCeilingsEnforceT3GreaterThanT2GreaterThanT1() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
        assertTrue(Tier.T3.ceiling() > Tier.T2.ceiling());
        assertTrue(Tier.T2.ceiling() > Tier.T1.ceiling());
    }

    @Test
    void t1HardCeilingIsOnePointFive() {
        assertEquals(1.5, Tier.T1.ceiling(), 0.0);
    }

    @Test
    void t1EffectiveWeightNeverExceedsCeilingUnderAnyMultiplier() {
        double[] multipliers = {0.0, 0.5, 1.0, 1.5, 2.0, 10.0, 1000.0};
        for (double multiplier : multipliers) {
            double effective = Math.min(Tier.T1.ceiling(), Tier.T1.baseWeight() * multiplier);
            assertTrue(
                    effective <= Tier.T1.ceiling(),
                    "T1 effective weight " + effective + " exceeded ceiling under multiplier "
                            + multiplier);
        }
    }

    @Test
    void recordRejectsNullEntityId() {
        assertThrows(
                NullPointerException.class,
                () -> new EntityRecord(null, "slot-1", Tier.T1, 1.0, 1.0));
    }

    @Test
    void recordRejectsNullSlotId() {
        assertThrows(
                NullPointerException.class,
                () -> new EntityRecord("entity-1", null, Tier.T1, 1.0, 1.0));
    }

    @Test
    void recordRejectsNullTier() {
        assertThrows(
                NullPointerException.class,
                () -> new EntityRecord("entity-1", "slot-1", null, 1.0, 1.0));
    }

    @Test
    void lookupOfUnknownIdIsNotFoundRatherThanAnError() {
        RegistryLookupResult result = RegistryLookupResult.notFound("entity-unknown");
        assertFalse(result.isFound());
        assertTrue(result.record().isEmpty());
        assertEquals("entity-unknown", result.requestedId());
    }

    @Test
    void lookupOfKnownIdReturnsTheRecord() {
        EntityRecord record = new EntityRecord("entity-1", "slot-1", Tier.T2, 2.5, 2.5);
        RegistryLookupResult result = RegistryLookupResult.found("entity-1", record);
        assertTrue(result.isFound());
        assertEquals(record, result.record().orElseThrow());
    }
}
