package com.eneik.inspector.retrieval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class RetrievalInspectionServiceTest {

    private InMemoryRetrievalInspectionRepository repository;
    private RetrievalInspectionService service;

    @BeforeEach
    void setUp() {
        repository = new InMemoryRetrievalInspectionRepository();
        service = new RetrievalInspectionService(repository);
    }

    private static RetrievalRunView run(String runId, double weight) {
        RetrievalSlotView slot = new RetrievalSlotView(0, "ENT-001", weight, "T3", "higher effective_weight first");
        return new RetrievalRunView(runId, "higher effective_weight first", List.of(slot));
    }

    @Test
    void returnsRankedSlotsWithWeightsAndTieBreak() {
        repository.put(run("run-a", 5.0));

        RetrievalRunView view = service.getRun("run-a");

        assertEquals("run-a", view.getRunId());
        assertEquals("higher effective_weight first", view.getTieBreakDescription());
        assertEquals(1, view.getSlots().size());
        assertEquals(5.0, view.getSlots().get(0).getEffectiveWeight(), 1e-9);
        assertEquals("ENT-001", view.getSlots().get(0).getEntityCode());
    }

    @Test
    void unknownRunYieldsNotFound() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.getRun("missing"));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    void historyIsLimitedAndStablySorted() {
        repository.put(run("run-c", 1.0));
        repository.put(run("run-a", 2.0));
        repository.put(run("run-b", 3.0));

        List<RetrievalRunView> history = service.getHistory(2);

        assertEquals(2, history.size());
        assertEquals("run-a", history.get(0).getRunId());
        assertEquals("run-b", history.get(1).getRunId());
    }

    @Test
    void historyLimitIsClampedToAtLeastOne() {
        repository.put(run("run-a", 1.0));

        List<RetrievalRunView> history = service.getHistory(0);

        assertEquals(1, history.size());
        assertTrue(history.get(0).getRunId().equals("run-a"));
    }
}
