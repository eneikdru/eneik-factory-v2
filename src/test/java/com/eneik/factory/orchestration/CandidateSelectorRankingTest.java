package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Integration-style ranking test: seeds a mixed-tier candidate set and proves the
 * returned order matches the effective weights computed by the single shared
 * {@link EffectiveWeight} function, with no consumer recomputing a weight.
 */
class CandidateSelectorRankingTest {

    private static final double EPSILON = 1e-9d;

    @Test
    @DisplayName("Mixed-tier candidates are ordered by descending effective weight")
    void mixedTierOrderingMatchesEffectiveWeights() {
        List<CandidateSelector.Candidate> candidates = new ArrayList<>(Arrays.asList(
                new CandidateSelector.Candidate("c-t1", "T1", 0.2d),
                new CandidateSelector.Candidate("c-t3", "T3", 0.2d),
                new CandidateSelector.Candidate("c-t2", "T2", 0.2d),
                new CandidateSelector.Candidate("c-t1-high", "T1", 100.0d)));

        List<CandidateSelector.Candidate> ordered = CandidateSelector.order(candidates);

        assertEquals(4, ordered.size());
        for (int i = 1; i < ordered.size(); i++) {
            double previous = ordered.get(i - 1).effectiveWeight();
            double current = ordered.get(i).effectiveWeight();
            assertTrue(previous >= current - EPSILON,
                    "Ordering violated at index " + i + ": " + previous + " < " + current);
        }
        assertEquals("c-t3", ordered.get(0).getId());
        assertEquals("c-t2", ordered.get(1).getId());
    }

    @Test
    @DisplayName("A T1 candidate can never outrank a T3 candidate at equal raw score")
    void t1NeverOutranksT3AtEqualRawScore() {
        CandidateSelector.Candidate t1 = new CandidateSelector.Candidate("a", "T1", 5.0d);
        CandidateSelector.Candidate t3 = new CandidateSelector.Candidate("b", "T3", 5.0d);
        List<CandidateSelector.Candidate> ordered =
                CandidateSelector.order(Arrays.asList(t1, t3));
        assertEquals("b", ordered.get(0).getId());
        assertTrue(t1.effectiveWeight() <= EffectiveWeight.T1_CEILING + EPSILON);
    }

    @Test
    @DisplayName("Candidate effective weight delegates to the shared function")
    void candidateDelegatesToSharedFunction() {
        CandidateSelector.Candidate candidate =
                new CandidateSelector.Candidate("x", "T2", 3.0d);
        assertEquals(EffectiveWeight.of("T2", 3.0d), candidate.effectiveWeight(), EPSILON);
    }

    @Test
    @DisplayName("Ties are broken by id ascending so ordering is deterministic")
    void tiesAreBrokenByIdAscending() {
        List<CandidateSelector.Candidate> ordered = CandidateSelector.order(Arrays.asList(
                new CandidateSelector.Candidate("zeta", "T2", 1.0d),
                new CandidateSelector.Candidate("alpha", "T2", 1.0d)));
        assertEquals("alpha", ordered.get(0).getId());
        assertEquals("zeta", ordered.get(1).getId());
    }

    @Test
    @DisplayName("An empty candidate list yields no next candidate")
    void emptyListYieldsNoNext() {
        assertNull(CandidateSelector.next(new ArrayList<>()));
    }
}
