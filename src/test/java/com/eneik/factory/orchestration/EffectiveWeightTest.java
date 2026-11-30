package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class EffectiveWeightTest {

    private static final double EPSILON = 1e-9d;

    @Test
    void clampsToTierBaseAndCeiling() {
        assertEquals(5.0d, EffectiveWeight.of(EffectiveWeight.Tier.T3, 0.0d), EPSILON);
        assertEquals(8.0d, EffectiveWeight.of(EffectiveWeight.Tier.T3, 99.0d), EPSILON);
        assertEquals(2.5d, EffectiveWeight.of(EffectiveWeight.Tier.T2, 0.1d), EPSILON);
        assertEquals(4.0d, EffectiveWeight.of(EffectiveWeight.Tier.T2, 99.0d), EPSILON);
        assertEquals(1.0d, EffectiveWeight.of(EffectiveWeight.Tier.T1, 0.0d), EPSILON);
        assertEquals(1.5d, EffectiveWeight.of(EffectiveWeight.Tier.T1, 99.0d), EPSILON);
    }

    @Test
    void rejectsInvalidInput() {
        assertThrows(IllegalArgumentException.class, () -> EffectiveWeight.of(null, 1.0d));
        assertThrows(IllegalArgumentException.class, () -> EffectiveWeight.of(EffectiveWeight.Tier.T3, -1.0d));
        assertThrows(IllegalArgumentException.class,
                () -> EffectiveWeight.of(EffectiveWeight.Tier.T3, Double.NaN));
    }

    @Test
    void selectorOrdersByEffectiveWeightThenSequence() {
        CandidateSelector selector = new CandidateSelector();
        Candidate t1 = new Candidate("a", EffectiveWeight.Tier.T1, 1.5d, 0L);
        Candidate t2 = new Candidate("b", EffectiveWeight.Tier.T2, 4.0d, 0L);
        Candidate t3 = new Candidate("c", EffectiveWeight.Tier.T3, 5.0d, 0L);

        Optional<Candidate> next = selector.selectNext(List.of(t1, t2, t3));
        assertTrue(next.isPresent());
        assertEquals("c", next.get().id());

        Candidate t3Later = new Candidate("d", EffectiveWeight.Tier.T3, 5.0d, 1L);
        Optional<Candidate> tie = selector.selectNext(List.of(t3Later, t3));
        assertTrue(tie.isPresent());
        assertEquals("c", tie.get().id());
    }
}
