package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pins the tier contract itself.
 *
 * <p>The ceiling is only meaningful if the tier table declares the values the
 * brief requires. If someone edits {@link Tier} to raise the T1 ceiling, the
 * falsification suite would still pass against the edited table; this test is
 * the guard that makes such an edit fail.
 */
class TierContractTest {

    private static final double EPSILON = 1e-9d;

    @Test
    @DisplayName("T1 declares base 1.0 and a hard ceiling of 1.5")
    void t1Contract() {
        assertEquals(1.0d, Tier.T1.baseWeight(), EPSILON);
        assertEquals(1.5d, Tier.T1.ceiling(), EPSILON);
    }

    @Test
    @DisplayName("T2 declares base 2.5 and a ceiling of 4.0")
    void t2Contract() {
        assertEquals(2.5d, Tier.T2.baseWeight(), EPSILON);
        assertEquals(4.0d, Tier.T2.ceiling(), EPSILON);
    }

    @Test
    @DisplayName("T3 declares base 5.0 and a ceiling of 8.0")
    void t3Contract() {
        assertEquals(5.0d, Tier.T3.baseWeight(), EPSILON);
        assertEquals(8.0d, Tier.T3.ceiling(), EPSILON);
    }

    @Test
    @DisplayName("Tier order is T3 >> T2 >> T1 at base weights")
    void tierOrderAtBaseWeights() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
    }

    @Test
    @DisplayName("Every tier ceiling is at least its base weight")
    void ceilingsAreReachable() {
        for (Tier tier : Tier.values()) {
            assertTrue(tier.ceiling() >= tier.baseWeight(),
                    "Ceiling below base weight for tier " + tier);
        }
    }
}
