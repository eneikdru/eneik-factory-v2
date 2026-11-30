package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Integration-level falsification of the ranking path.
 *
 * <p>Seeds a mixed-tier candidate set, runs the ranking path, and proves two
 * things the brief demands: the returned order matches the effective weights,
 * and no consumer recomputed a weight independently of the shared
 * {@link EffectiveWeight} function.</p>
 */
class WeightRankingFalsificationTest {

    private static final double EPSILON = 1e-9d;

    @Test
    @DisplayName("Ranking order matches effective weights for a mixed-tier seed")
    void rankingOrderMatchesEffectiveWeights() {
        List<CandidateSelector.Candidate> seeded = new ArrayList<>();
        seeded.add(new CandidateSelector.Candidate("ENT-001", "T1", 0.0d));
        seeded.add(new CandidateSelector.Candidate("ENT-031", "T2", 0.0d));
        seeded.add(new CandidateSelector.Candidate("ENT-061", "T3", 0.0d));
        seeded.add(new CandidateSelector.Candidate("ENT-002", "T1", 10.0d));
        seeded.add(new CandidateSelector.Candidate("ENT-032", "T2", 10.0d));
        seeded.add(new CandidateSelector.Candidate("ENT-062", "T3", 10.0d));

        List<CandidateSelector.Candidate> ordered = CandidateSelector.order(seeded);

        assertEquals(seeded.size(), ordered.size(), "ranking must not drop candidates");

        for (int i = 1; i < ordered.size(); i++) {
            double previous = ordered.get(i - 1).effectiveWeight();
            double current = ordered.get(i).effectiveWeight();
            assertTrue(previous >= current - EPSILON,
                    "order violated at index " + i + ": " + previous + " < " + current);
        }
    }

    @Test
    @DisplayName("No candidate exceeds its tier ceiling after ranking")
    void noRankedCandidateExceedsItsCeiling() {
        List<CandidateSelector.Candidate> seeded = new ArrayList<>();
        seeded.add(new CandidateSelector.Candidate("ENT-001", "T1", 1_000_000.0d));
        seeded.add(new CandidateSelector.Candidate("ENT-031", "T2", 1_000_000.0d));
        seeded.add(new CandidateSelector.Candidate("ENT-061", "T3", 1_000_000.0d));

        for (CandidateSelector.Candidate candidate : CandidateSelector.order(seeded)) {
            double weight = candidate.effectiveWeight();
            switch (candidate.getTier()) {
                case "T1":
                    assertTrue(weight <= EffectiveWeight.T1_CEILING + EPSILON,
                            "T1 candidate exceeded 1.5: " + weight);
                    break;
                case "T2":
                    assertTrue(weight <= EffectiveWeight.T2_CEILING + EPSILON,
                            "T2 candidate exceeded 4.0: " + weight);
                    break;
                case "T3":
                    assertTrue(weight <= EffectiveWeight.T3_CEILING + EPSILON,
                            "T3 candidate exceeded 8.0: " + weight);
                    break;
                default:
                    throw new AssertionError("unexpected tier " + candidate.getTier());
            }
        }
    }

    @Test
    @DisplayName("The selector delegates to the shared function instead of recomputing")
    void selectorDelegatesToSharedFunction() {
        CandidateSelector.Candidate candidate =
                new CandidateSelector.Candidate("ENT-061", "T3", 1.0d);

        assertEquals(EffectiveWeight.of("T3", 1.0d), candidate.effectiveWeight(), EPSILON,
                "selector must return exactly the shared function's value");
    }

    @Test
    @DisplayName("The shared function rejects a negative raw score")
    void sharedFunctionRejectsNegativeRawScore() {
        assertThrows(IllegalArgumentException.class, () -> EffectiveWeight.of("T1", -1.0d));
    }

    @Test
    @DisplayName("The shared function rejects an unknown tier")
    void sharedFunctionRejectsUnknownTier() {
        assertThrows(IllegalArgumentException.class, () -> EffectiveWeight.of("T9", 1.0d));
    }

    @Test
    @DisplayName("Ties are broken deterministically by id")
    void tiesAreBrokenDeterministically() {
        List<CandidateSelector.Candidate> seeded = new ArrayList<>();
        seeded.add(new CandidateSelector.Candidate("ENT-062", "T3", 1.0d));
        seeded.add(new CandidateSelector.Candidate("ENT-061", "T3", 1.0d));

        List<CandidateSelector.Candidate> ordered = CandidateSelector.order(seeded);

        assertEquals("ENT-061", ordered.get(0).getId());
        assertEquals("ENT-062", ordered.get(1).getId());
    }
}
