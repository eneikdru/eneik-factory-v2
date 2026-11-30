package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class CandidateSelectorTest {

    @Test
    void orderingFollowsEffectiveWeight() {
        Candidate low = new Candidate("a", CandidateTier.T1, 1.0);
        Candidate mid = new Candidate("b", CandidateTier.T2, 1.0);
        Candidate high = new Candidate("c", CandidateTier.T3, 1.0);

        List<Candidate> ordered = CandidateSelector.order(Arrays.asList(low, high, mid));

        assertEquals(Arrays.asList(high, mid, low), ordered);
        assertEquals(5.0, EffectiveWeight.of(high), 1e-9);
        assertEquals(2.5, EffectiveWeight.of(mid), 1e-9);
        assertEquals(1.0, EffectiveWeight.of(low), 1e-9);
    }

    @Test
    void tiesAreBrokenByIdForDeterministicOrdering() {
        Candidate first = new Candidate("a", CandidateTier.T3, 1.0);
        Candidate second = new Candidate("b", CandidateTier.T3, 1.0);

        List<Candidate> ordered = CandidateSelector.order(Arrays.asList(second, first));

        assertEquals(Arrays.asList(first, second), ordered);
    }

    @Test
    void selectNextReturnsHighestWeightedCandidate() {
        Candidate low = new Candidate("a", CandidateTier.T1, 1.0);
        Candidate high = new Candidate("b", CandidateTier.T3, 1.0);

        Candidate next = CandidateSelector.selectNext(Arrays.asList(low, high));

        assertEquals(high, next);
    }

    @Test
    void selectNextReturnsNullWhenNoCandidates() {
        assertNull(CandidateSelector.selectNext(Arrays.asList()));
    }

    @Test
    void orderingIsStableAcrossRepeatedCalls() {
        Candidate a = new Candidate("a", CandidateTier.T2, 2.0);
        Candidate b = new Candidate("b", CandidateTier.T3, 1.0);
        List<Candidate> input = Arrays.asList(a, b);

        List<Candidate> first = CandidateSelector.order(input);
        List<Candidate> second = CandidateSelector.order(input);

        assertEquals(first, second);
        assertTrue(EffectiveWeight.of(first.get(0)) >= EffectiveWeight.of(first.get(1)));
    }
}
