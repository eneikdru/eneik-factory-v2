package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class CandidateSelectorTest {

    private static final double EPSILON = 1e-9;

    @Test
    void tierCeilingsAreEnforced() {
        assertEquals(8.0, EffectiveWeight.of("T3", 100.0), EPSILON);
        assertEquals(4.0, EffectiveWeight.of("T2", 100.0), EPSILON);
        assertEquals(1.5, EffectiveWeight.of("T1", 100.0), EPSILON);
    }

    @Test
    void t3OutranksT2OutranksT1() {
        CandidateSelector.Candidate t1 = new CandidateSelector.Candidate("c1", "T1", 0.5);
        CandidateSelector.Candidate t2 = new CandidateSelector.Candidate("c2", "T2", 0.5);
        CandidateSelector.Candidate t3 = new CandidateSelector.Candidate("c3", "T3", 0.5);

        List<CandidateSelector.Candidate> ordered =
                CandidateSelector.order(List.of(t1, t2, t3));

        assertEquals("c3", ordered.get(0).getId());
        assertEquals("c2", ordered.get(1).getId());
        assertEquals("c1", ordered.get(2).getId());
        assertTrue(ordered.get(0).effectiveWeight() > ordered.get(1).effectiveWeight());
        assertTrue(ordered.get(1).effectiveWeight() > ordered.get(2).effectiveWeight());
    }

    @Test
    void tiesAreBrokenByIdForDeterminism() {
        CandidateSelector.Candidate a = new CandidateSelector.Candidate("a", "T2", 1.0);
        CandidateSelector.Candidate b = new CandidateSelector.Candidate("b", "T2", 1.0);
        List<CandidateSelector.Candidate> ordered = CandidateSelector.order(List.of(b, a));
        assertEquals("a", ordered.get(0).getId());
        assertEquals("b", ordered.get(1).getId());
    }

    @Test
    void nextReturnsNullForEmptyList() {
        assertNull(CandidateSelector.next(List.of()));
    }

    @Test
    void unknownTierIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> EffectiveWeight.of("T9", 1.0));
    }
}
