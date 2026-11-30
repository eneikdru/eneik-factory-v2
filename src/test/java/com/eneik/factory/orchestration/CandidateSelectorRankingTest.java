package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Integration-level ranking test over a mixed-tier candidate set.
 *
 * <p>Proves that the ranking path returns candidates ordered by effective
 * weight, that tier order is respected, and that no consumer recomputes a
 * weight independently of the single {@link EffectiveWeight} function.</p>
 */
class CandidateSelectorRankingTest {

    private static final double EPSILON = 1e-9d;

    @Test
    @DisplayName("Mixed-tier candidates are ordered by effective weight descending")
    void mixedTierCandidatesAreOrderedByEffectiveWeight() {
        List<CandidateSelector.Candidate> candidates = new ArrayList<>();
        candidates.add(new CandidateSelector.Candidate("t1-low", "T1", 0.0d));
        candidates.add(new CandidateSelector.Candidate("t3-high", "T3", 2.0d));
        candidates.add(new CandidateSelector.Candidate("t2-mid", "T2", 1.0d));
        candidates.add(new CandidateSelector.Candidate("t1-ceiling", "T1", 10.0d));

        List<CandidateSelector.Candidate> ordered = CandidateSelector.order(candidates);

        assertEquals(4, ordered.size(), "ordering must not drop candidates");
        for (int i = 1; i < ordered.size(); i++) {
            double previous = ordered.get(i - 1).effectiveWeight();
            double current = ordered.get(i).effectiveWeight();
            assertTrue(previous >= current - EPSILON,
                    "candidate " + ordered.get(i - 1).getId() + " (" + previous
                            + ") must not rank below " + ordered.get(i).getId()
                            + " (" + current + ")");
        }
    }

    @Test
    @DisplayName("A T3 candidate outranks a T1 candidate at the T1 hard ceiling")
    void t3OutranksT1AtT1Ceiling() {
        CandidateSelector.Candidate t1AtCeiling =
                new CandidateSelector.Candidate("t1", "T1", 1_000_000.0d);
        CandidateSelector.Candidate t3AtBase =
                new CandidateSelector.Candidate("t3", "T3", 0.0d);

        CandidateSelector.Candidate next =
                CandidateSelector.next(List.of(t1AtCeiling, t3AtBase));

        assertEquals("t3", next.getId(),
                "T3 base weight must outrank a T1 candidate pinned at its hard ceiling");
    }

    @Test
    @DisplayName("The selector delegates to the single EffectiveWeight function")
    void selectorDelegatesToSingleWeightFunction() {
        CandidateSelector.Candidate candidate =
                new CandidateSelector.Candidate("t2", "T2", 1.5d);

        assertEquals(EffectiveWeight.of("T2", 1.5d), candidate.effectiveWeight(), EPSILON,
                "the selector must not hold a second weighting formula");
    }

    @Test
    @DisplayName("Ties are broken by id ascending so ordering is deterministic")
    void tiesAreBrokenByIdAscending() {
        CandidateSelector.Candidate alpha =
                new CandidateSelector.Candidate("alpha", "T2", 1.0d);
        CandidateSelector.Candidate beta =
                new CandidateSelector.Candidate("beta", "T2", 1.0d);

        List<CandidateSelector.Candidate> ordered =
                CandidateSelector.order(List.of(beta, alpha));

        assertEquals("alpha", ordered.get(0).getId());
        assertEquals("beta", ordered.get(1).getId());
    }

    @Test
    @DisplayName("An empty candidate list yields a null next candidate")
    void emptyListYieldsNullNext() {
        assertNull(CandidateSelector.next(List.of()));
    }
}
