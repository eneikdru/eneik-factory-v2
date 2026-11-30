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
    void tierBasesAndCeilingsAreExact() {
        assertEquals(5.0d, EffectiveWeight.of(EffectiveWeight.Tier.T3, 0.0d), EPSILON);
        assertEquals(8.0d, EffectiveWeight.of(EffectiveWeight.Tier.T3, 100.0d), EPSILON);
        assertEquals(2.5d, EffectiveWeight.of(EffectiveWeight.Tier.T2, 0.0d), EPSILON);
        assertEquals(4.0d, EffectiveWeight.of(EffectiveWeight.Tier.T2, 100.0d), EPSILON);
        assertEquals(1.0d, EffectiveWeight.of(EffectiveWeight.Tier.T1, 0.0d), EPSILON);
        assertEquals(1.5d, EffectiveWeight.of(EffectiveWeight.Tier.T1, 100.0d), EPSILON);
    }

    @Test
    void negativeOrNonFiniteBoostIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> EffectiveWeight.of(EffectiveWeight.Tier.T3, -1.0d));
        assertThrows(IllegalArgumentException.class,
                () -> EffectiveWeight.of(EffectiveWeight.Tier.T3, Double.NaN));
        assertThrows(IllegalArgumentException.class,
                () -> EffectiveWeight.of(null, 0.0d));
    }

    @Test
    void selectionOrdersBySharedEffectiveWeight() {
        CandidateWorkItem t1 = new CandidateWorkItem("a", EffectiveWeight.Tier.T1, 0.5d);
        CandidateWorkItem t2 = new CandidateWorkItem("b", EffectiveWeight.Tier.T2, 0.0d);
        CandidateWorkItem t3 = new CandidateWorkItem("c", EffectiveWeight.Tier.T3, 0.0d);

        Optional<CandidateWorkItem> next = CandidateSelector.selectNext(List.of(t1, t2, t3));

        assertTrue(next.isPresent());
        assertEquals("c", next.get().id());
        assertEquals(5.0d, next.get().effectiveWeight(), EPSILON);
    }

    @Test
    void selectionIsDeterministicOnTies() {
        CandidateWorkItem first = new CandidateWorkItem("alpha", EffectiveWeight.Tier.T2, 0.0d);
        CandidateWorkItem second = new CandidateWorkItem("beta", EffectiveWeight.Tier.T2, 0.0d);

        assertEquals("alpha", CandidateSelector.selectNext(List.of(second, first)).orElseThrow().id());
    }
}
