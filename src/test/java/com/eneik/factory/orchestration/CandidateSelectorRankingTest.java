package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Integration-style ranking test: seeds a mixed-tier candidate set and proves the
 * returned order matches the effective weights, and that the selector delegates to
 * the single shared {@link EffectiveWeight} function instead of recomputing a weight.
 */
class CandidateSelectorRankingTest {

    private static final double EPSILON = 1e-9d;

    @Test
    @DisplayName("Mixed-tier candidates are ordered by descending effective weight")
    void ordersByDescendingEffectiveWeight() {
        List<CandidateSelector.Candidate> candidates = List.of(
                new CandidateSelector.Candidate("t1-low", "T1", 0.0d),
                new CandidateSelector.Candidate("t3-high", "T3", 2.0d),
                new CandidateSelector.Candidate("t2-mid", "T2", 1.0d),
                new CandidateSelector.Candidate("t1-saturated", "T1", 1_000_000.0d));

        List<CandidateSelector.Candidate> ordered = CandidateSelector.order(candidates);

        assertEquals(List.of("t3-high", "t2-mid", "t1-saturated", "t1-low"),
                ordered.stream().map(CandidateSelector.Candidate::getId).toList());
    }

    @Test
    @DisplayName("No candidate's effective weight exceeds its tier ceiling")
    void noCandidateExceedsItsTierCeiling() {
        List<CandidateSelector.Candidate> candidates = List.of(
                new CandidateSelector.Candidate("t1", "T1", 1_000_000.0d),
                new CandidateSelector.Candidate("t2", "T2", 1_000_000.0d),
                new CandidateSelector.Candidate("t3", "T3", 1_000_000.0d));

        for (CandidateSelector.Candidate candidate : candidates) {
            double ceiling = EffectiveWeight.of(candidate.getTier(), 0.0d) > 0.0d
                    ? ceilingFor(candidate.getTier())
                    : ceilingFor(candidate.getTier());
            assertTrue(candidate.effectiveWeight() <= ceiling + EPSILON,
                    candidate.getId() + " exceeded its tier ceiling");
        }
    }

    @Test
    @DisplayName("The selector delegates to the shared EffectiveWeight function")
    void selectorDelegatesToSharedFunction() {
        CandidateSelector.Candidate candidate = new CandidateSelector.Candidate("x", "T2", 1.0d);

        assertEquals(EffectiveWeight.of("T2", 1.0d), candidate.effectiveWeight(), EPSILON,
                "the selector must not recompute a weight independently");
    }

    @Test
    @DisplayName("Ties are broken by id ascending so ordering is deterministic")
    void tiesAreBrokenById() {
        List<CandidateSelector.Candidate> candidates = List.of(
                new CandidateSelector.Candidate("b", "T1", 0.5d),
                new CandidateSelector.Candidate("a", "T1", 0.5d));

        List<CandidateSelector.Candidate> ordered = CandidateSelector.order(candidates);

        assertEquals(List.of("a", "b"),
                ordered.stream().map(CandidateSelector.Candidate::getId).toList());
    }

    @Test
    @DisplayName("next() returns the highest-weight candidate, or null when empty")
    void nextReturnsHighestOrNull() {
        CandidateSelector.Candidate top = CandidateSelector.next(List.of(
                new CandidateSelector.Candidate("low", "T1", 0.0d),
                new CandidateSelector.Candidate("high", "T3", 1.0d)));

        assertEquals("high", top.getId());
        assertNull(CandidateSelector.next(List.of()));
    }

    private static double ceilingFor(String tier) {
        switch (tier.trim().toUpperCase()) {
            case "T3":
                return EffectiveWeight.T3_CEILING;
            case "T2":
                return EffectiveWeight.T2_CEILING;
            case "T1":
                return EffectiveWeight.T1_CEILING;
            default:
                throw new IllegalArgumentException("Unknown tier: " + tier);
        }
    }
}
