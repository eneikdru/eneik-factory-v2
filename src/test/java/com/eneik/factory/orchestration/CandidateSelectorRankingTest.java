package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Integration-level falsification of the ranking path.
 *
 * <p>Seeds a mixed-tier candidate set, runs the real ordering path, and checks
 * that the returned order matches the effective weights. It also proves that
 * no consumer recomputes a weight independently: every candidate's reported
 * effective weight must equal the single shared {@link EffectiveWeight}
 * function's output for the same inputs.</p>
 */
class CandidateSelectorRankingTest {

    private static CandidateSelector.Candidate candidate(String id, String tier, double rawScore) {
        return new CandidateSelector.Candidate(id, tier, rawScore);
    }

    @Test
    @DisplayName("mixed-tier candidates are ordered by effective weight, not raw score")
    void mixedTierOrderingFollowsEffectiveWeight() {
        // A T1 candidate with a huge raw score must still rank below a T3
        // candidate with a small raw score, because the T1 ceiling is 1.5.
        List<CandidateSelector.Candidate> seeded = new ArrayList<>(Arrays.asList(
                candidate("t1-huge", "T1", 1_000_000.0d),
                candidate("t3-small", "T3", 0.1d),
                candidate("t2-mid", "T2", 0.5d)));

        List<CandidateSelector.Candidate> ordered = CandidateSelector.order(seeded);

        assertEquals(3, ordered.size());
        assertEquals("t3-small", ordered.get(0).getId(),
                "T3 must outrank T1 even when T1 has an enormous raw score");
        assertEquals("t2-mid", ordered.get(1).getId());
        assertEquals("t1-huge", ordered.get(2).getId());

        // The order must be non-increasing in effective weight.
        for (int i = 1; i < ordered.size(); i++) {
            assertTrue(ordered.get(i - 1).effectiveWeight() >= ordered.get(i).effectiveWeight(),
                    "ordering violated descending effective weight at index " + i);
        }
    }

    @Test
    @DisplayName("no consumer recomputes a weight independently of the shared function")
    void noIndependentWeightRecomputation() {
        List<CandidateSelector.Candidate> seeded = Arrays.asList(
                candidate("a", "T1", 0.0d),
                candidate("b", "T1", 0.4d),
                candidate("c", "T2", 1.0d),
                candidate("d", "T3", 2.0d),
                candidate("e", "T3", 100.0d));

        for (CandidateSelector.Candidate c : seeded) {
            double expected = EffectiveWeight.of(c.getTier(), c.getRawScore());
            assertEquals(expected, c.effectiveWeight(), 0.0d,
                    "candidate " + c.getId() + " reported a weight that differs from the shared function");
        }
    }

    @Test
    @DisplayName("ceilings hold through the ranking path for extreme raw scores")
    void ceilingsHoldThroughRankingPath() {
        List<CandidateSelector.Candidate> seeded = Arrays.asList(
                candidate("t1", "T1", 1_000_000.0d),
                candidate("t2", "T2", 1_000_000.0d),
                candidate("t3", "T3", 1_000_000.0d));

        for (CandidateSelector.Candidate c : CandidateSelector.order(seeded)) {
            double w = c.effectiveWeight();
            switch (c.getTier()) {
                case "T1" -> assertTrue(w <= 1.5d, "T1 exceeded 1.5 through ranking path: " + w);
                case "T2" -> assertTrue(w <= 4.0d, "T2 exceeded 4.0 through ranking path: " + w);
                case "T3" -> assertTrue(w <= 8.0d, "T3 exceeded 8.0 through ranking path: " + w);
                default -> throw new AssertionError("unexpected tier " + c.getTier());
            }
        }
    }

    @Test
    @DisplayName("ties are broken deterministically by id ascending")
    void tiesAreBrokenDeterministically() {
        List<CandidateSelector.Candidate> seeded = Arrays.asList(
                candidate("zeta", "T1", 0.0d),
                candidate("alpha", "T1", 0.0d),
                candidate("mike", "T1", 0.0d));

        List<CandidateSelector.Candidate> ordered = CandidateSelector.order(seeded);
        assertEquals("alpha", ordered.get(0).getId());
        assertEquals("mike", ordered.get(1).getId());
        assertEquals("zeta", ordered.get(2).getId());
    }

    @Test
    @DisplayName("next() returns the top candidate and null for an empty set")
    void nextReturnsTopOrNull() {
        CandidateSelector.Candidate top = CandidateSelector.next(Arrays.asList(
                candidate("low", "T1", 0.0d),
                candidate("high", "T3", 0.0d)));
        assertNotNull(top);
        assertEquals("high", top.getId());
        assertNull(CandidateSelector.next(List.of()));
    }
}
