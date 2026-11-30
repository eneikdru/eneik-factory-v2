package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Falsification suite for the ranking path.
 *
 * <p>Seeds a mixed-tier candidate set and proves that the returned order
 * matches the effective weights produced by the single shared
 * {@link EffectiveWeight} function, and that no consumer recomputes a weight
 * independently.</p>
 */
class CandidateSelectorFalsificationTest {

    private static final double EPSILON = 1e-9d;

    @Test
    @DisplayName("mixed-tier ranking follows effective weight, not raw score")
    void mixedTierRankingFollowsEffectiveWeight() {
        List<CandidateSelector.Candidate> candidates = new ArrayList<>();
        // A T1 candidate with a huge raw score must still lose to a T3 candidate
        // with a modest raw score, because the ceiling clamps T1 at 1.5.
        candidates.add(new CandidateSelector.Candidate("ENT-T1", "T1", 1_000_000.0d));
        candidates.add(new CandidateSelector.Candidate("ENT-T2", "T2", 1.0d));
        candidates.add(new CandidateSelector.Candidate("ENT-T3", "T3", 0.5d));

        List<CandidateSelector.Candidate> ordered = CandidateSelector.order(candidates);

        assertEquals("ENT-T3", ordered.get(0).getId());
        assertEquals("ENT-T2", ordered.get(1).getId());
        assertEquals("ENT-T1", ordered.get(2).getId());
    }

    @Test
    @DisplayName("every ranked candidate's weight equals the shared function's output")
    void noConsumerRecomputesWeightIndependently() {
        List<CandidateSelector.Candidate> candidates = List.of(
                new CandidateSelector.Candidate("ENT-001", "T1", 0.0d),
                new CandidateSelector.Candidate("ENT-002", "T1", 10.0d),
                new CandidateSelector.Candidate("ENT-003", "T2", 2.0d),
                new CandidateSelector.Candidate("ENT-004", "T3", 1e6));

        for (CandidateSelector.Candidate candidate : candidates) {
            double expected = EffectiveWeight.of(candidate.getTier(), candidate.getRawScore());
            assertEquals(expected, candidate.effectiveWeight(), EPSILON,
                    () -> "candidate " + candidate.getId() + " recomputed its weight");
        }
    }

    @Test
    @DisplayName("ranking is total and deterministic on ties")
    void rankingIsDeterministicOnTies() {
        List<CandidateSelector.Candidate> candidates = List.of(
                new CandidateSelector.Candidate("ENT-B", "T1", 0.0d),
                new CandidateSelector.Candidate("ENT-A", "T1", 0.0d));

        List<CandidateSelector.Candidate> first = CandidateSelector.order(candidates);
        List<CandidateSelector.Candidate> second = CandidateSelector.order(candidates);

        assertEquals("ENT-A", first.get(0).getId());
        assertEquals(first.get(0).getId(), second.get(0).getId());
        assertEquals(first.get(1).getId(), second.get(1).getId());
    }

    @Test
    @DisplayName("a negative raw score is rejected, not silently clamped")
    void negativeRawScoreIsRejected() {
        CandidateSelector.Candidate candidate =
                new CandidateSelector.Candidate("ENT-NEG", "T1", -1.0d);
        assertThrows(IllegalArgumentException.class, candidate::effectiveWeight);
    }

    @Test
    @DisplayName("an empty candidate list yields no next candidate")
    void emptyListYieldsNoNext() {
        assertTrue(CandidateSelector.next(List.of()) == null);
    }
}
