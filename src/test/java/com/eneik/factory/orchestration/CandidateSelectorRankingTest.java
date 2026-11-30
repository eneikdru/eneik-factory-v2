package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Integration-level check that the ranking path orders candidates by the shared
 * effective-weight function and that no consumer recomputes a weight of its own.
 */
class CandidateSelectorRankingTest {

    @Test
    @DisplayName("mixed-tier candidates are ordered by effective weight, T3 first")
    void mixedTierCandidatesAreOrderedByEffectiveWeight() {
        List<CandidateSelector.Candidate> candidates = new ArrayList<>();
        candidates.add(new CandidateSelector.Candidate("ENT-001", "T1", 0.0d));
        candidates.add(new CandidateSelector.Candidate("ENT-002", "T3", 0.0d));
        candidates.add(new CandidateSelector.Candidate("ENT-003", "T2", 0.0d));

        List<CandidateSelector.Candidate> ordered = CandidateSelector.order(candidates);

        assertEquals(3, ordered.size());
        assertEquals("ENT-002", ordered.get(0).getId());
        assertEquals("ENT-003", ordered.get(1).getId());
        assertEquals("ENT-001", ordered.get(2).getId());
    }

    @Test
    @DisplayName("a saturated T1 candidate never outranks a T2 candidate")
    void saturatedT1NeverOutranksT2() {
        List<CandidateSelector.Candidate> candidates = new ArrayList<>();
        candidates.add(new CandidateSelector.Candidate("ENT-001", "T1", 1_000_000.0d));
        candidates.add(new CandidateSelector.Candidate("ENT-002", "T2", 0.0d));

        List<CandidateSelector.Candidate> ordered = CandidateSelector.order(candidates);

        assertEquals("ENT-002", ordered.get(0).getId());
        assertTrue(ordered.get(0).effectiveWeight() >= ordered.get(1).effectiveWeight());
    }

    @Test
    @DisplayName("candidate effective weight equals the shared function result")
    void candidateWeightEqualsSharedFunction() {
        CandidateSelector.Candidate candidate = new CandidateSelector.Candidate("ENT-001", "T1", 10.0d);
        assertEquals(EffectiveWeight.of("T1", 10.0d), candidate.effectiveWeight(), 0.0d);
        assertEquals(EffectiveWeight.T1_CEILING, candidate.effectiveWeight(), 0.0d);
    }

    @Test
    @DisplayName("ties are broken deterministically by id ascending")
    void tiesAreBrokenByIdAscending() {
        List<CandidateSelector.Candidate> candidates = new ArrayList<>();
        candidates.add(new CandidateSelector.Candidate("ENT-009", "T2", 0.0d));
        candidates.add(new CandidateSelector.Candidate("ENT-004", "T2", 0.0d));

        List<CandidateSelector.Candidate> ordered = CandidateSelector.order(candidates);

        assertEquals("ENT-004", ordered.get(0).getId());
        assertEquals("ENT-009", ordered.get(1).getId());
    }

    @Test
    @DisplayName("next returns the highest effective weight candidate")
    void nextReturnsHighestWeight() {
        List<CandidateSelector.Candidate> candidates = new ArrayList<>();
        candidates.add(new CandidateSelector.Candidate("ENT-001", "T1", 0.0d));
        candidates.add(new CandidateSelector.Candidate("ENT-002", "T3", 0.0d));

        CandidateSelector.Candidate next = CandidateSelector.next(candidates);

        assertEquals("ENT-002", next.getId());
    }
}
