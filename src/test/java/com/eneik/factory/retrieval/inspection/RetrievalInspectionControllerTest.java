package com.eneik.factory.retrieval.inspection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class RetrievalInspectionControllerTest {

    @Test
    void inspectDelegatesToService() {
        RetrievalInspectionService service = new RetrievalInspectionService();
        service.recordRun("run-1", "DONE", List.of(
                new RankedSlotView(0, "ENT-001", "SLOT-00", 5.0, "T3")));
        RetrievalInspectionController controller = new RetrievalInspectionController(service);

        RetrievalInspectionView view = controller.inspect("run-1");

        assertEquals("run-1", view.getRunId());
        assertEquals(1, view.getSlots().size());
        assertNotNull(view.getTieBreak());
    }

    @Test
    void unknownRunMapsTo404() {
        RetrievalInspectionController controller =
                new RetrievalInspectionController(new RetrievalInspectionService());

        ResponseEntity<java.util.Map<String, String>> response =
                controller.handleUnknownRun(new UnknownRunException("nope"));

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        assertEquals("run_not_found", response.getBody().get("error"));
    }

    @Test
    void historyPassesLimitThrough() {
        RetrievalInspectionService service = new RetrievalInspectionService();
        service.recordRun("run-a", "DONE", List.of());
        service.recordRun("run-b", "DONE", List.of());
        RetrievalInspectionController controller = new RetrievalInspectionController(service);

        assertEquals(1, controller.history(1).size());
    }
}
