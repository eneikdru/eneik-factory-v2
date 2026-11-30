package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class CandidateSelectorTest {

    @Test
    void selectsHighestEffectiveWeight() {
        List<WorkItem> candidates = List.of(
                new WorkItem("a", 1.0),
                new WorkItem("b", 5.0),
                new WorkItem("c", 2.5));

        Optional<WorkItem> next = CandidateSelector.selectNext(candidates);
        assertTrue(next.isPresent());
        assertEquals("b", next.get().getId());
    }

    @Test
    void tiesAreBrokenByIdAscending() {
        List<WorkItem> candidates = List.of(
                new WorkItem("z", 5.0),
                new WorkItem("a", 5.0));

        Optional<WorkItem> next = CandidateSelector.selectNext(candidates);
        assertTrue(next.isPresent());
        assertEquals("a", next.get().getId());
    }

    @Test
    void emptyCandidatesYieldEmpty() {
        assertTrue(CandidateSelector.selectNext(List.of()).isEmpty());
    }
}
