package com.eneik.factory.retrieval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class RetrievalInspectionControllerTest {

    private RunRetrievalReadModel readModel;
    private RetrievalInspectionController controller;

    @BeforeEach
    void setUp() {
        readModel = new RunRetrievalReadModel();
        controller = new RetrievalInspectionController(readModel);
    }

    private static RetrievalSlotView slot(String id, String entity, double weight, String tier) {
        return new RetrievalSlotView(id, entity, 0, weight, tier, RunRetrievalReadModel.TIE_BREAK_DESCRIPTION);
    }

    @Test
    void returnsRankedSlotsWithWeightsAndTieBreak() {
        readModel.record("run-1", List.of(
                slot("SLOT-01", "ENT-002", 2.5, "T2"),
                slot("SLOT-00", "ENT-001", 5.0, "T3")));

        ResponseEntity<RunRetrievalView> response = controller.retrieval("run-1");

        assertEquals(HttpStatus.OK, response.getStatusCode());
        RunRetrievalView body = response.getBody();
        assertEquals("run-1", body.getRunId());
        assertEquals(RunRetrievalReadModel.TIE_BREAK_DESCRIPTION, body.getTieBreakDescription());
        assertEquals(2, body.getSlots().size());
        assertEquals("ENT-001", body.getSlots().get(0).getEntityCode());
        assertEquals(5.0, body.getSlots().get(0).getEffectiveWeight(), 1e-9);
        assertEquals("ENT-002", body.getSlots().get(1).getEntityCode());
        assertEquals(2.5, body.getSlots().get(1).getEffectiveWeight(), 1e-9);
    }

    @Test
    void unknownRunYieldsNotFound() {
        ResponseEntity<RunRetrievalView> response = controller.retrieval("missing");
        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    }

    @Test
    void historyRespectsLimitAndIsStable() {
        readModel.record("run-a", List.of(slot("SLOT-00", "ENT-001", 5.0, "T3")));
        readModel.record("run-b", List.of(slot("SLOT-00", "ENT-001", 5.0, "T3")));
        readModel.record("run-c", List.of(slot("SLOT-00", "ENT-001", 5.0, "T3")));

        ResponseEntity<List<RunRetrievalView>> response = controller.history(2);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        List<RunRetrievalView> page = response.getBody();
        assertEquals(2, page.size());
        assertEquals("run-c", page.get(0).getRunId());
        assertEquals("run-b", page.get(1).getRunId());
    }

    @Test
    void historyLimitIsClampedAndNeverNegative() {
        readModel.record("run-a", List.of(slot("SLOT-00", "ENT-001", 5.0, "T3")));

        assertTrue(controller.history(-5).getBody().isEmpty());
        assertEquals(1, controller.history(10_000).getBody().size());
    }
}
