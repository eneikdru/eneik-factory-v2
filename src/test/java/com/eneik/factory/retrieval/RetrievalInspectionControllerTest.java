package com.eneik.factory.retrieval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RetrievalInspectionControllerTest {

    private static final String AUTH = "Bearer test-token";

    private RetrievalInspectionService service;
    private RetrievalInspectionController controller;

    @BeforeEach
    void setUp() {
        service = new RetrievalInspectionService();
        controller = new RetrievalInspectionController(service);
    }

    private static RankedSlotView slot(int index, String entity, String tier,
                                       String base, String effective, int tieBreak) {
        return new RankedSlotView(index, entity, tier,
                new BigDecimal(base), new BigDecimal(effective), tieBreak);
    }

    @Test
    void returnsRankedSlotsWithWeightsAndTieBreakDescription() {
        service.registerRun("run-1", List.of(
                slot(0, "ENT-001", "T1", "1.0", "1.0", 0),
                slot(1, "ENT-002", "T3", "5.0", "8.0", 1),
                slot(2, "ENT-003", "T2", "2.5", "4.0", 2)));

        RetrievalInspectionController.ApiResponse response =
                controller.inspectRun("run-1", AUTH);

        assertEquals(RetrievalInspectionController.STATUS_OK, response.getStatus());
        Map<String, Object> body = response.getBody();
        assertEquals("run-1", body.get("runId"));
        assertEquals(RetrievalInspectionService.TIE_BREAK_DESCRIPTION, body.get("tieBreak"));

        @SuppressWarnings("unchecked")
        List<RankedSlotView> slots = (List<RankedSlotView>) body.get("slots");
        assertEquals(3, slots.size());
        assertEquals("ENT-002", slots.get(0).getEntityCode());
        assertEquals("ENT-003", slots.get(1).getEntityCode());
        assertEquals("ENT-001", slots.get(2).getEntityCode());

        assertEquals(0, new BigDecimal("8.0").compareTo(slots.get(0).getEffectiveWeight()));
        assertEquals(0, new BigDecimal("4.0").compareTo(slots.get(1).getEffectiveWeight()));
        assertEquals(0, new BigDecimal("1.0").compareTo(slots.get(2).getEffectiveWeight()));
    }

    @Test
    void unknownRunReturnsNotFoundContractResponse() {
        RetrievalInspectionController.ApiResponse response =
                controller.inspectRun("missing-run", AUTH);

        assertEquals(RetrievalInspectionController.STATUS_NOT_FOUND, response.getStatus());
        assertEquals("RUN_NOT_FOUND", response.getBody().get("code"));
        assertFalse(response.getBody().containsKey("slots"));
    }

    @Test
    void serviceThrowsTypedExceptionForUnknownRun() {
        assertThrows(RetrievalRunNotFoundException.class,
                () -> service.rankedSlots("missing-run"));
    }

    @Test
    void unauthenticatedCallerIsDeniedBeforeAnyRunDataIsRead() {
        service.registerRun("run-1", List.of(slot(0, "ENT-001", "T1", "1.0", "1.0", 0)));

        RetrievalInspectionController.ApiResponse response =
                controller.inspectRun("run-1", null);

        assertEquals(RetrievalInspectionController.STATUS_UNAUTHORIZED, response.getStatus());
        assertEquals("UNAUTHENTICATED", response.getBody().get("code"));
        assertFalse(response.getBody().containsKey("slots"));
    }

    @Test
    void historyRespectsLimitAndIsStable() {
        for (int i = 0; i < 5; i++) {
            service.registerRun("run-" + i,
                    List.of(slot(0, "ENT-001", "T1", "1.0", "1.0", 0)));
        }

        RetrievalInspectionController.ApiResponse first = controller.listRuns(2, AUTH);
        RetrievalInspectionController.ApiResponse second = controller.listRuns(2, AUTH);

        assertEquals(RetrievalInspectionController.STATUS_OK, first.getStatus());
        @SuppressWarnings("unchecked")
        List<String> firstIds = (List<String>) first.getBody().get("runIds");
        @SuppressWarnings("unchecked")
        List<String> secondIds = (List<String>) second.getBody().get("runIds");

        assertEquals(2, firstIds.size());
        assertEquals(firstIds, secondIds);
        assertEquals(List.of("run-4", "run-3"), firstIds);
    }

    @Test
    void historyLimitIsBoundedByMaximum() {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < RetrievalInspectionService.MAX_HISTORY_LIMIT + 10; i++) {
            String id = "run-" + i;
            ids.add(id);
            service.registerRun(id, List.of(slot(0, "ENT-001", "T1", "1.0", "1.0", 0)));
        }

        List<String> history = service.history(Integer.MAX_VALUE);

        assertEquals(RetrievalInspectionService.MAX_HISTORY_LIMIT, history.size());
        assertTrue(history.contains("run-" + (ids.size() - 1)));
    }

    @Test
    void negativeLimitIsRejected() {
        RetrievalInspectionController.ApiResponse response = controller.listRuns(-1, AUTH);

        assertEquals(RetrievalInspectionController.STATUS_BAD_REQUEST, response.getStatus());
        assertEquals("INVALID_LIMIT", response.getBody().get("code"));
    }
}
