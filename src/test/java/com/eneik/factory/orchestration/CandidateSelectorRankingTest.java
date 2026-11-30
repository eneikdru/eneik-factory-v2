package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Integration-style ranking test: seeds a mixed-tier candidate set and proves the
 * returned order matches the shared effective-weight function, so no consumer
 * recomputes a weight independently.
 */
class CandidateSelectorRankingTest {

    private static final double TOLERANCE = 1e-9d;

    private static List<CandidateSelector.Candidate> mixedTierCandidates() {
        List<CandidateSelector.Candidate> candidates = new ArrayList<>();
        candidates.add(new CandidateSelector.Candidate("c-t1-low", "T1", 0.0d));
        candidates.add(new CandidateSelector.Candidate("c-t1-high", "T1", 10.0d));
        candidates.add(new CandidateSelector.Candidate("c-t2-mid", "T2", 1.0d));
        candidates.add(new CandidateSelector.Candidate("c-t2-high", "T2", 10.0d));
        candidates.add(new CandidateSelector.Candidate("c-t3-low", "T3", 0.0d));
        candidates.add(new CandidateSelector.Candidate("c-t3-high", "T3", 10.0d));
        return candidates;
    }

    @Test
    @DisplayName("Ranking order matches the shared effective-weight function")
    void rankingMatchesSharedEffectiveWeight() {
        List<CandidateSelector.Candidate> ordered = CandidateSelector.order(mixedTierCandidates());

        for (int i = 1; i < ordered.size(); i++) {
            double previous = ordered.get(i - 1).effectiveWeight();
            double current = ordered.get(i).effectiveWeight();
            assertTrue(previous >= current - TOLERANCE,
                    "Ordering violated at index " + i + ": " + previous + " < " + current);
        }

        for (CandidateSelector.Candidate candidate : ordered) {
            double expected = EffectiveWeight.of(candidate.getTier(), candidate.getRawScore());
            assertEquals(expected, candidate.effectiveWeight(), TOLERANCE,
                    "Candidate " + candidate.getId()
                            + " did not use the shared effective-weight function");
        }
    }

    @Test
    @DisplayName("The highest-tier candidate is selected first")
    void highestTierIsSelectedFirst() {
        CandidateSelector.Candidate next = CandidateSelector.next(mixedTierCandidates());
        assertEquals("c-t3-high", next.getId());
    }

    @Test
    @DisplayName("No ranked candidate exceeds its tier ceiling")
    void noRankedCandidateExceedsItsCeiling() {
        for (CandidateSelector.Candidate candidate : CandidateSelector.order(mixedTierCandidates())) {
            double ceiling = EffectiveWeight.of(candidate.getTier(), Double.MAX_VALUE);
            assertTrue(candidate.effectiveWeight() <= ceiling + TOLERANCE,
                    "Candidate " + candidate.getId() + " exceeded its tier ceiling");
        }
    }

    @Test
    @DisplayName("Ties are broken deterministically by id ascending")
    void tiesAreBrokenByIdAscending() {
        List<CandidateSelector.Candidate> tied = new ArrayList<>();
        tied.add(new CandidateSelector.Candidate("b", "T1", 0.0d));
        tied.add(new CandidateSelector.Candidate("a", "T1", 0.0d));
        tied.add(new CandidateSelector.Candidate("c", "T1", 0.0d));

        List<CandidateSelector.Candidate> ordered = CandidateSelector.order(tied);
        assertEquals("a", ordered.get(0).getId());
        assertEquals("b", ordered.get(1).getId());
        assertEquals("c", ordered.get(2).getId());
    }
}
