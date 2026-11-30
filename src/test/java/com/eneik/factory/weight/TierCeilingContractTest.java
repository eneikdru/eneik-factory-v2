package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pins the authoritative tier constants that the falsification suite relies on.
 *
 * <p>If someone re-declares a ceiling elsewhere or edits these values, this test
 * fails loudly instead of letting the ceiling tests silently drift with the
 * implementation they are supposed to constrain.
 */
class TierCeilingContractTest {

    @Test
    @DisplayName("T1 is base 1.0 with a hard ceiling of 1.5")
    void t1Constants() {
        assertEquals(1.0d, Tier.T1.baseWeight(), 0.0d);
        assertEquals(1.5d, Tier.T1.ceiling(), 0.0d);
    }

    @Test
    @DisplayName("T2 is base 2.5 with a ceiling of 4.0")
    void t2Constants() {
        assertEquals(2.5d, Tier.T2.baseWeight(), 0.0d);
        assertEquals(4.0d, Tier.T2.ceiling(), 0.0d);
    }

    @Test
    @DisplayName("T3 is base 5.0 with a ceiling of 8.0")
    void t3Constants() {
        assertEquals(5.0d, Tier.T3.baseWeight(), 0.0d);
        assertEquals(8.0d, Tier.T3.ceiling(), 0.0d);
    }

    @Test
    @DisplayName("Tier order is T3 >> T2 >> T1 at base weight")
    void tierOrderAtBaseWeight() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight(), "T3 base must exceed T2 base");
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight(), "T2 base must exceed T1 base");
        assertTrue(Tier.T3.ceiling() > Tier.T2.ceiling(), "T3 ceiling must exceed T2 ceiling");
        assertTrue(Tier.T2.ceiling() > Tier.T1.ceiling(), "T2 ceiling must exceed T1 ceiling");
    }
}
