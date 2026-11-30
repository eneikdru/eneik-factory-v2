package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.factory.weight.EffectiveWeightCalculator;
import com.eneik.factory.weight.Tier;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Integration test for the ranking path: seeds a mixed-tier candidate set and
 * asserts that the returned order matches the effective weights and that no
 * consumer recomputed a weight independently of the canonical calculator.
 */
class WeightedRankingIntegrationTest {

    private static final double EPSILON = 1e-9;

    private final EffectiveWeightCalculator canonical = new EffectiveWeightCalculator();

    @Test
    void mixedTierRankingMatchesEffectiveWeights() {
        CandidateSelector.Candidate t1 = new CandidateSelector.Candidate("c1", "T1", 0.5d);
        CandidateSelector.Candidate t2 = new CandidateSelector.Candidate("c2", "T2", 0.5d);
        CandidateSelector.Candidate t3 = new CandidateSelector.Candidate("c3", "T3", 0.5d);

        List<CandidateSelector.Candidate> ordered =
                CandidateSelector.order(List.of(t1, t2, t3));

        assertEquals("c3", ordered.get(0).getId());
        assertEquals("c2", ordered.get(1).getId());
        assertEquals("c1", ordered.get(2).getId());

        assertTrue(ordered.get(0).effectiveWeight() > ordered.get(1).effectiveWeight());
        assertTrue(ordered.get(1).effectiveWeight() > ordered.get(2).effectiveWeight());
    }

    @Test
    void noConsumerRecomputesWeightIndependently() {
        CandidateSelector.Candidate t1 = new CandidateSelector.Candidate("c1", "T1", 0.5d);
        CandidateSelector.Candidate t2 = new CandidateSelector.Candidate("c2", "T2", 0.5d);
        CandidateSelector.Candidate t3 = new CandidateSelector.Candidate("c3", "T3", 0.5d);

        for (CandidateSelector.Candidate candidate : List.of(t1, t2, t3)) {
            Tier tier = Tier.valueOf(candidate.getTier());
            double expected = canonical.compute(tier, candidate.getRawScore());
            assertEquals(expected, candidate.effectiveWeight(), EPSILON,
                    () -> "candidate " + candidate.getId() + " diverged from the canonical calculator");
        }
    }

    @Test
    void extremeMultipliersDoNotReorderTiers() {
        CandidateSelector.Candidate t1 = new CandidateSelector.Candidate("c1", "T1", 1.0e6d);
        CandidateSelector.Candidate t2 = new CandidateSelector.Candidate("c2", "T2", 1.0e6d);
        CandidateSelector.Candidate t3 = new CandidateSelector.Candidate("c3", "T3", 1.0e6d);

        List<CandidateSelector.Candidate> ordered =
                CandidateSelector.order(List.of(t1, t2, t3));

        assertEquals("c3", ordered.get(0).getId());
        assertEquals("c2", ordered.get(1).getId());
        assertEquals("c1", ordered.get(2).getId());
        assertTrue(ordered.get(0).effectiveWeight() <= 8.0d + EPSILON);
        assertTrue(ordered.get(1).effectiveWeight() <= 4.0d + EPSILON);
        assertTrue(ordered.get(2).effectiveWeight() <= 1.5d + EPSILON);
    }
}
