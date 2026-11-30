package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.factory.weight.EffectiveWeightCalculator;
import com.eneik.factory.weight.Tier;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Integration test for the ranking path: seeds a mixed-tier candidate set and
 * proves the returned order matches the canonical effective weights.
 *
 * <p>If any consumer recomputed a weight independently, the ordering asserted
 * here would diverge from {@link EffectiveWeightCalculator} and fail.
 */
class CandidateSelectorRankingTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    @DisplayName("Mixed-tier ranking follows effective weights, not raw scores")
    void mixedTierRankingFollowsEffectiveWeights() {
        List<CandidateSelector.Candidate> candidates = new ArrayList<>();
        // A T1 candidate with a huge raw score must still lose to a T3 candidate.
        candidates.add(new CandidateSelector.Candidate("t1-huge", "T1", 1_000_000.0d));
        candidates.add(new CandidateSelector.Candidate("t3-small", "T3", 1.0d));
        candidates.add(new CandidateSelector.Candidate("t2-mid", "T2", 1.0d));

        List<CandidateSelector.Candidate> ordered = CandidateSelector.order(candidates);

        assertEquals(3, ordered.size());
        assertEquals("t3-small", ordered.get(0).getId(),
                "T3 must rank first despite the T1 candidate's larger raw score");
        assertEquals("t2-mid", ordered.get(1).getId());
        assertEquals("t1-huge", ordered.get(2).getId());
    }

    @Test
    @DisplayName("Every ranked candidate's weight equals the canonical calculator output")
    void noConsumerRecomputesWeightIndependently() {
        List<CandidateSelector.Candidate> candidates = new ArrayList<>();
        candidates.add(new CandidateSelector.Candidate("a", "T1", 0.5d));
        candidates.add(new CandidateSelector.Candidate("b", "T1", 10.0d));
        candidates.add(new CandidateSelector.Candidate("c", "T2", 2.0d));
        candidates.add(new CandidateSelector.Candidate("d", "T3", 1.5d));
        candidates.add(new CandidateSelector.Candidate("e", "T3", 1_000_000.0d));

        List<CandidateSelector.Candidate> ordered = CandidateSelector.order(candidates);

        for (CandidateSelector.Candidate candidate : ordered) {
            Tier tier = Tier.valueOf(candidate.getTier());
            double expected = calculator.compute(tier, candidate.getRawScore());
            assertEquals(Double.doubleToLongBits(expected),
                    Double.doubleToLongBits(candidate.effectiveWeight()),
                    "candidate " + candidate.getId()
                            + " must use the canonical calculator, not a local formula");
        }
    }

    @Test
    @DisplayName("Ranking is monotonically non-increasing in effective weight")
    void rankingIsMonotonic() {
        List<CandidateSelector.Candidate> candidates = new ArrayList<>();
        candidates.add(new CandidateSelector.Candidate("x", "T1", 0.0d));
        candidates.add(new CandidateSelector.Candidate("y", "T2", 1.0d));
        candidates.add(new CandidateSelector.Candidate("z", "T3", 2.0d));
        candidates.add(new CandidateSelector.Candidate("w", "T1", 1.5d));

        List<CandidateSelector.Candidate> ordered = CandidateSelector.order(candidates);

        for (int i = 1; i < ordered.size(); i++) {
            double previous = ordered.get(i - 1).effectiveWeight();
            double current = ordered.get(i).effectiveWeight();
            assertTrue(previous >= current,
                    "ranking must be non-increasing but " + previous + " < " + current);
        }
    }

    @Test
    @DisplayName("Ties are broken deterministically by id ascending")
    void tiesAreBrokenById() {
        List<CandidateSelector.Candidate> candidates = new ArrayList<>();
        candidates.add(new CandidateSelector.Candidate("zeta", "T1", 1.0d));
        candidates.add(new CandidateSelector.Candidate("alpha", "T1", 1.0d));

        List<CandidateSelector.Candidate> ordered = CandidateSelector.order(candidates);

        assertEquals("alpha", ordered.get(0).getId());
        assertEquals("zeta", ordered.get(1).getId());
    }

    @Test
    @DisplayName("next() returns the highest effective weight candidate")
    void nextReturnsHighestEffectiveWeight() {
        List<CandidateSelector.Candidate> candidates = new ArrayList<>();
        candidates.add(new CandidateSelector.Candidate("low", "T1", 1_000_000.0d));
        candidates.add(new CandidateSelector.Candidate("high", "T3", 1.0d));

        CandidateSelector.Candidate next = CandidateSelector.next(candidates);

        assertNotNull(next);
        assertEquals("high", next.getId());
    }
}
