package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class CandidateSelectorTest {

    @Test
    void modernTierOutweighsAnyNumberOfLowerTiers() {
        assertEquals(8.0, EffectiveWeight.of(EffectiveWeight.Tier.T3, 100.0), 1e-9);
        assertEquals(1.5, EffectiveWeight.of(EffectiveWeight.Tier.T1, 100.0), 1e-9);
        assertTrue(EffectiveWeight.of(EffectiveWeight.Tier.T3, 0.0)
                > EffectiveWeight.of(EffectiveWeight.Tier.T2, 0.0));
    }

    @Test
    void selectsHighestWeightAndBreaksTiesById() {
        List<CandidateSelector.Candidate> candidates = List.of(
                new CandidateSelector.Candidate("b", EffectiveWeight.Tier.T2, 0.0),
                new CandidateSelector.Candidate("a", EffectiveWeight.Tier.T2, 0.0),
                new CandidateSelector.Candidate("c", EffectiveWeight.Tier.T1, 0.0));

        assertEquals("a", CandidateSelector.selectNext(candidates).orElseThrow().id());
    }

    @Test
    void emptyCandidateListSelectsNothing() {
        assertTrue(CandidateSelector.selectNext(List.of()).isEmpty());
    }
}
