package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Proves the tier ordering T3 &gt;&gt; T2 &gt;&gt; T1 is a stored fact of the
 * {@link Tier} enum, not an assumption repeated in consumer code.
 */
class TierOrderingTest {

    @Test
    @DisplayName("base weights are strictly ordered T3 > T2 > T1")
    void baseWeightsAreStrictlyOrdered() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
    }

    @Test
    @DisplayName("ceilings are strictly ordered T3 > T2 > T1")
    void ceilingsAreStrictlyOrdered() {
        assertTrue(Tier.T3.ceiling() > Tier.T2.ceiling());
        assertTrue(Tier.T2.ceiling() > Tier.T1.ceiling());
    }

    @Test
    @DisplayName("no tier ceiling is below its own base weight")
    void ceilingNeverBelowBase() {
        for (Tier tier : Tier.values()) {
            assertTrue(tier.ceiling() >= tier.baseWeight(),
                    tier + " ceiling must not be below its base weight");
        }
    }

    @Test
    @DisplayName("tier ceilings match the contractual values")
    void ceilingsMatchContract() {
        assertEquals(1.5d, Tier.T1.ceiling(), 0.0d);
        assertEquals(4.0d, Tier.T2.ceiling(), 0.0d);
        assertEquals(8.0d, Tier.T3.ceiling(), 0.0d);
    }
}
