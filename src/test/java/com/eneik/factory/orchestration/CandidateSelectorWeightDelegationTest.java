package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Integration-style verification that the ranking path orders candidates by the
 * canonical effective weight and that no consumer recomputes a weight
 * independently.
 *
 * <p>Popper D008: the test seeds a mixed-tier registry, runs the ranking path,
 * and asserts the returned order matches the effective weights produced by the
 * single shared formula. If a consumer had its own formula, the order would
 * diverge for at least one of the extreme multipliers below.</p>
 */
class CandidateSelectorWeightDelegationTest {

    @Test
    @DisplayName("Ranking follows the canonical effective weight for a mixed-tier seed")
    void rankingFollowsCanonicalEffectiveWeight() {
        List<CandidateSelector.Candidate> seeded = List.of(
                new CandidateSelector.Candidate("ENT-001", "T1", 0.0d),
                new CandidateSelector.Candidate("ENT-031", "T2", 0.0d),
                new CandidateSelector.Candidate("ENT-061", "T3", 0.0d),
                new CandidateSelector.Candidate("ENT-002", "T1", 10.0d),
                new CandidateSelector.Candidate("ENT-032", "T2", 10.0d),
                new CandidateSelector.Candidate("ENT-062", "T3", 10.0d));

        List<CandidateSelector.Candidate> ordered = CandidateSelector.order(seeded);

        for (int i = 1; i < ordered.size(); i++) {
            double previous = ordered.get(i - 1).effectiveWeight();
            double current = ordered.get(i).effectiveWeight();
            assertTrue(previous >= current,
                    "ranking must be descending by effective weight but "
                            + ordered.get(i - 1).getId() + " (" + previous + ") came before "
                            + ordered.get(i).getId() + " (" + current + ")");
        }

        for (CandidateSelector.Candidate candidate : ordered) {
            double canonical = EffectiveWeight.of(candidate.getTier(), candidate.getRawScore());
            assertEquals(canonical, candidate.effectiveWeight(), 1e-9d,
                    "candidate " + candidate.getId()
                            + " recomputed its weight independently of the canonical formula");
        }
    }

    @Test
    @DisplayName("Extreme multipliers cannot lift a T1 candidate above a T3 candidate")
    void extremeMultipliersCannotInvertTierOrder() {
        List<CandidateSelector.Candidate> seeded = List.of(
                new CandidateSelector.Candidate("ENT-001", "T1", 1_000_000.0d),
                new CandidateSelector.Candidate("ENT-061", "T3", 0.0d));

        List<CandidateSelector.Candidate> ordered = CandidateSelector.order(seeded);

        assertEquals("ENT-061", ordered.get(0).getId(),
                "a T3 candidate at base must outrank a T1 candidate at an extreme multiplier");
        assertTrue(ordered.get(0).effectiveWeight() > ordered.get(1).effectiveWeight(),
                "T3 base weight must strictly exceed the T1 hard ceiling");
    }

    @Test
    @DisplayName("Ties are broken deterministically by id ascending")
    void tiesAreBrokenDeterministically() {
        List<CandidateSelector.Candidate> seeded = List.of(
                new CandidateSelector.Candidate("ENT-002", "T1", 0.0d),
                new CandidateSelector.Candidate("ENT-001", "T1", 0.0d));

        List<CandidateSelector.Candidate> ordered = CandidateSelector.order(seeded);

        assertEquals("ENT-001", ordered.get(0).getId());
        assertEquals("ENT-002", ordered.get(1).getId());
    }
}
