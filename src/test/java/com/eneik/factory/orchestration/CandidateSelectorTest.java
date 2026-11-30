package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class CandidateSelectorTest {

    @Test
    void t3OutranksT2AndT1() {
        CandidateSelector selector = new CandidateSelector();
        List<Candidate> candidates = Arrays.asList(
                new Candidate("a", "T1", 1.5),
                new Candidate("b", "T2", 4.0),
                new Candidate("c", "T3", 5.0));

        Optional<Candidate> next = selector.selectNext(candidates);

        assertTrue(next.isPresent());
        assertEquals("c", next.get().id());
    }

    @Test
    void capsAreEnforcedByTheSharedFormula() {
        assertEquals(1.5, EffectiveWeight.of("T1", 99.0), 1e-9);
        assertEquals(4.0, EffectiveWeight.of("T2", 99.0), 1e-9);
        assertEquals(8.0, EffectiveWeight.of("T3", 99.0), 1e-9);
        assertEquals(1.0, EffectiveWeight.of("T1", -5.0), 1e-9);
    }

    @Test
    void tiesAreBrokenDeterministicallyById() {
        CandidateSelector selector = new CandidateSelector();
        List<Candidate> candidates = Arrays.asList(
                new Candidate("z", "T3", 5.0),
                new Candidate("m", "T3", 5.0));

        assertEquals("m", selector.selectNext(candidates).get().id());
    }

    @Test
    void emptyListYieldsNoSelection() {
        assertTrue(new CandidateSelector().selectNext(Arrays.asList()).isEmpty());
    }
}
