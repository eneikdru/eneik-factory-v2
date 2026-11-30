package com.eneik.factory.retrieval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RetrievalInspectionControllerTest {

    private InMemoryRetrievalInspectionRepository repository;
    private RetrievalInspectionController controller;

    @BeforeEach
    void setUp() {
        repository = new InMemoryRetrievalInspectionRepository();
        controller = new RetrievalInspectionController(repository);
    }

    @Test
    void returnsRankedSlotsWithWeightsAndTieBreak() {
        repository.put("run-1", List.of(
                new RetrievalSlot("ENT-002", 2.5, "T2", 0),
                new RetrievalSlot("ENT-001", 5.0, "T3", 0),
                new RetrievalSlot("ENT-003", 2.5, "T2", 0)));

        RetrievalInspectionController.Response response = controller.inspectRun("run-1", true);

        assertEquals(200, response.getStatus());
        @SuppressWarnings("unchecked")
        Map<String, Object> body = (Map<String, Object>) response.getBody();
        assertEquals("run-1", body.get("runId"));
        assertEquals("descending effective weight, then ascending entity code", body.get("tieBreak"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> slots = (List<Map<String, Object>>) body.get("slots");
        assertEquals(3, slots.size());
        assertEquals("ENT-001", slots.get(0).get("entityCode"));
        assertEquals(5.0, ((Number) slots.get(0).get("weight")).doubleValue(), 1e-9);
        assertEquals("ENT-002", slots.get(1).get("entityCode"));
        assertEquals("ENT-003", slots.get(2).get("entityCode"));
        assertEquals(1, slots.get(0).get("rank"));
    }

    @Test
    void unknownRunReturns404() {
        RetrievalInspectionController.Response response = controller.inspectRun("missing", true);
        assertEquals(404, response.getStatus());
        @SuppressWarnings("unchecked")
        Map<String, Object> body = (Map<String, Object>) response.getBody();
        assertEquals("run_not_found", body.get("error"));
    }

    @Test
    void unauthenticatedCallerIsDeniedBeforeReadingData() {
        repository.put("run-1", List.of(new RetrievalSlot("ENT-001", 5.0, "T3", 0)));
        RetrievalInspectionController.Response response = controller.inspectRun("run-1", false);
        assertEquals(401, response.getStatus());
        assertInstanceOf(Map.class, response.getBody());
    }

    @Test
    void historyRespectsLimitAndIsStable() {
        repository.put("run-a", List.of(new RetrievalSlot("ENT-001", 5.0, "T3", 0)));
        repository.put("run-b", List.of(new RetrievalSlot("ENT-001", 5.0, "T3", 0)));
        repository.put("run-c", List.of(new RetrievalSlot("ENT-001", 5.0, "T3", 0)));

        RetrievalInspectionController.Response response = controller.history(2, true);
        assertEquals(200, response.getStatus());
        @SuppressWarnings("unchecked")
        Map<String, Object> body = (Map<String, Object>) response.getBody();
        @SuppressWarnings("unchecked")
        List<String> runIds = (List<String>) body.get("runIds");
        assertEquals(2, runIds.size());
        assertEquals("run-c", runIds.get(0));
        assertEquals("run-b", runIds.get(1));
    }

    @Test
    void historyRejectsNonPositiveLimit() {
        RetrievalInspectionController.Response response = controller.history(0, true);
        assertEquals(400, response.getStatus());
        assertTrue(response.getBody() instanceof Map);
    }
}
