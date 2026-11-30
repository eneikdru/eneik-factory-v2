package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Integration-level check that the ranking path consumes the shared
 * {@link EffectiveWeight} function and never recomputes a weight of its own.
 *
 * <p>If a consumer re-derived a formula, the ordering asserted here would drift
 * from the canonical resolver and the test would fail (BARCAN-TAG-00 single
 * source of truth for weighting).</p>
 */
class CandidateSelectorRankingTest {

    private static final double EPSILON = 1e-9d;

    @Test
    @DisplayName("mixed-tier candidates are ordered by effective weight, not by raw score")
    void mixedTierCandidatesAreOrderedByEffectiveWeight() {
        List<CandidateSelector.Candidate> candidates = new ArrayList<>();
        // A T1 candidate with a huge raw score must still lose to a T3 candidate.
        candidates.add(new CandidateSelector.Candidate("t1-huge", "T1", 100.0d));
        candidates.add(new CandidateSelector.Candidate("t3-small", "T3", 0.0d));
        candidates.add(new CandidateSelector.Candidate("t2-mid", "T2", 1.0d));

        List<CandidateSelector.Candidate> ordered = CandidateSelector.order(candidates);

        assertEquals(List.of("t3-small", "t2-mid", "t1-huge"), ids(ordered),
                "ranking must follow effective weight: T3 ceiling 8.0 > T2 3.5 > T1 ceiling 1.5");
    }

    @Test
    @DisplayName("each candidate's effective weight equals the canonical resolver output")
    void rankingUsesTheCanonicalResolver() {
        List<CandidateSelector.Candidate> candidates = List.of(
                new CandidateSelector.Candidate("a", "T1", 0.0d),
                new CandidateSelector.Candidate("b", "T1", 10.0d),
                new CandidateSelector.Candidate("c", "T2", 10.0d),
                new CandidateSelector.Candidate("d", "T3", 10.0d),
                new CandidateSelector.Candidate("e", "T3", 0.0d));

        for (CandidateSelector.Candidate candidate : candidates) {
            double expected = EffectiveWeight.of(candidate.getTier(), candidate.getRawScore());
            assertEquals(expected, candidate.effectiveWeight(), EPSILON,
                    "candidate " + candidate.getId() + " must not recompute its own weight");
        }
    }

    @Test
    @DisplayName("ordering is deterministic and ties break by id ascending")
    void tiesBreakByIdAscending() {
        List<CandidateSelector.Candidate> candidates = List.of(
                new CandidateSelector.Candidate("zeta", "T1", 10.0d),
                new CandidateSelector.Candidate("alpha", "T1", 10.0d),
                new CandidateSelector.Candidate("mike", "T1", 10.0d));

        assertEquals(List.of("alpha", "mike", "zeta"), ids(CandidateSelector.order(candidates)));
    }

    @Test
    @DisplayName("no candidate in the ordered result exceeds its tier ceiling")
    void noOrderedCandidateExceedsItsCeiling() {
        List<CandidateSelector.Candidate> candidates = List.of(
                new CandidateSelector.Candidate("t1", "T1", 1_000_000.0d),
                new CandidateSelector.Candidate("t2", "T2", 1_000_000.0d),
                new CandidateSelector.Candidate("t3", "T3", 1_000_000.0d));

        for (CandidateSelector.Candidate candidate : CandidateSelector.order(candidates)) {
            double ceiling = EffectiveWeight.of(candidate.getTier(), 0.0d) == EffectiveWeight.T1_BASE
                    ? EffectiveWeight.T1_CEILING
                    : ("T2".equals(candidate.getTier()) ? EffectiveWeight.T2_CEILING : EffectiveWeight.T3_CEILING);
            assertTrue(candidate.effectiveWeight() <= ceiling + EPSILON,
                    candidate.getId() + " exceeded its tier ceiling");
        }
    }

    @Test
    @DisplayName("next() returns the highest-weight candidate and null for an empty list")
    void nextReturnsHighestWeightOrNull() {
        List<CandidateSelector.Candidate> candidates = List.of(
                new CandidateSelector.Candidate("low", "T1", 0.0d),
                new CandidateSelector.Candidate("high", "T3", 0.0d));

        assertEquals("high", CandidateSelector.next(candidates).getId());
        assertNull(CandidateSelector.next(List.of()));
    }

    private static List<String> ids(List<CandidateSelector.Candidate> candidates) {
        List<String> ids = new ArrayList<>(candidates.size());
        for (CandidateSelector.Candidate candidate : candidates) {
            ids.add(candidate.getId());
        }
        return ids;
    }
}
