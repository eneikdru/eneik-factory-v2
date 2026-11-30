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
 * Falsification suite for the ranking path.
 *
 * <p>Seeds a mixed-tier candidate list and asserts that the returned order
 * matches the effective weights computed by the single shared
 * {@link EffectiveWeight} function. A consumer that recomputed a weight
 * independently would produce a different order and fail here.</p>
 */
class CandidateSelectorFalsificationTest {

    @Test
    @DisplayName("mixed-tier candidates are ordered by effective weight, not raw score")
    void mixedTierOrderingMatchesEffectiveWeight() {
        List<CandidateSelector.Candidate> candidates = Arrays.asList(
                new CandidateSelector.Candidate("low-raw-high-tier", "T3", 0.0d),
                new CandidateSelector.Candidate("high-raw-low-tier", "T1", 100.0d),
                new CandidateSelector.Candidate("mid", "T2", 1.0d));

        List<CandidateSelector.Candidate> ordered = CandidateSelector.order(candidates);

        assertEquals(3, ordered.size());
        assertEquals("low-raw-high-tier", ordered.get(0).getId(),
                "T3 base weight must outrank a saturated T1 raw score");
        assertEquals("mid", ordered.get(1).getId());
        assertEquals("high-raw-low-tier", ordered.get(2).getId());

        for (int i = 1; i < ordered.size(); i++) {
            double previous = ordered.get(i - 1).effectiveWeight();
            double current = ordered.get(i).effectiveWeight();
            assertTrue(previous >= current,
                    "order violated at index " + i + ": " + previous + " < " + current);
        }
    }

    @Test
    @DisplayName("every candidate weight equals the shared EffectiveWeight function")
    void noConsumerRecomputesWeightIndependently() {
        List<CandidateSelector.Candidate> candidates = new ArrayList<>();
        candidates.add(new CandidateSelector.Candidate("a", "T1", 0.0d));
        candidates.add(new CandidateSelector.Candidate("b", "T1", 10.0d));
        candidates.add(new CandidateSelector.Candidate("c", "T2", 0.5d));
        candidates.add(new CandidateSelector.Candidate("d", "T3", 2.0d));

        for (CandidateSelector.Candidate candidate : candidates) {
            double expected = EffectiveWeight.of(candidate.getTier(), candidate.getRawScore());
            assertEquals(expected, candidate.effectiveWeight(), 0.0d,
                    "candidate " + candidate.getId() + " diverged from the shared function");
        }
    }

    @Test
    @DisplayName("ties are broken by id ascending so ordering is deterministic")
    void tiesAreBrokenDeterministically() {
        List<CandidateSelector.Candidate> candidates = Arrays.asList(
                new CandidateSelector.Candidate("zeta", "T1", 0.0d),
                new CandidateSelector.Candidate("alpha", "T1", 0.0d),
                new CandidateSelector.Candidate("mu", "T1", 0.0d));

        List<CandidateSelector.Candidate> ordered = CandidateSelector.order(candidates);

        assertEquals("alpha", ordered.get(0).getId());
        assertEquals("mu", ordered.get(1).getId());
        assertEquals("zeta", ordered.get(2).getId());
    }

    @Test
    @DisplayName("an empty candidate list yields no next candidate")
    void emptyListYieldsNullNext() {
        assertNull(CandidateSelector.next(new ArrayList<>()));
    }
}
