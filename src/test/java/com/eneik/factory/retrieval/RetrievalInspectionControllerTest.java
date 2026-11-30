package com.eneik.factory.retrieval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RetrievalInspectionControllerTest {

    private static final String TOKEN = "token-ok";

    private InMemoryRepository repository;
    private RetrievalInspectionController controller;

    @BeforeEach
    void setUp() {
        repository = new InMemoryRepository();
        repository.put(
                "run-1",
                List.of(
                        new RankedSlotView(1, "ENT-001", "SLOT-00", "T3", 5.0, 8.0, true),
                        new RankedSlotView(2, "ENT-002", "SLOT-01", "T2", 2.5, 4.0, true)));
        repository.put(
                "run-2",
                List.of(new RankedSlotView(1, "ENT-003", "SLOT-02", "T1", 1.0, 1.0, false)));
        RetrievalInspectionService service = new RetrievalInspectionService(repository);
        controller = new RetrievalInspectionController(service, token -> TOKEN.equals(token));
    }

    @Test
    void returnsRankedSlotsWithWeightsAndTieBreak() {
        RetrievalInspectionResponse response = controller.inspectRun(TOKEN, "run-1");

        assertEquals("run-1", response.getRunId());
        assertTrue(response.isWeighted());
        assertEquals(RetrievalInspectionService.TIE_BREAK, response.getTieBreak());
        assertEquals(2, response.getSlots().size());
        assertEquals(1, response.getSlots().get(0).getRank());
        assertEquals("ENT-001", response.getSlots().get(0).getEntityCode());
        assertEquals(8.0, response.getSlots().get(0).getEffectiveWeight(), 1e-9);
        assertEquals(2, response.getSlots().get(1).getRank());
        assertEquals(4.0, response.getSlots().get(1).getEffectiveWeight(), 1e-9);
    }

    @Test
    void unknownRunYieldsNotFound() {
        RunNotFoundException error =
                assertThrows(RunNotFoundException.class, () -> controller.inspectRun(TOKEN, "missing"));
        assertEquals("missing", error.getRunId());
        Map<String, Object> body = RetrievalInspectionController.errorBody(error);
        assertEquals("run_not_found", body.get("error"));
        assertEquals("missing", body.get("runId"));
    }

    @Test
    void unauthenticatedCallerIsDeniedBeforeAnyRead() {
        RetrievalInspectionController.AccessDeniedException error =
                assertThrows(
                        RetrievalInspectionController.AccessDeniedException.class,
                        () -> controller.inspectRun("bad-token", "run-1"));
        assertEquals("access_denied", RetrievalInspectionController.errorBody(error).get("error"));
        assertEquals(0, repository.readCount, "repository must not be touched before auth");
    }

    @Test
    void historyHonoursLimitAndStableSort() {
        List<String> runs = controller.listRuns(TOKEN, 1);
        assertEquals(1, runs.size());
        assertEquals("run-2", runs.get(0));
    }

    @Test
    void historyClampsOversizedLimit() {
        List<String> runs = controller.listRuns(TOKEN, 10_000);
        assertEquals(2, runs.size());
        assertEquals(RetrievalInspectionService.MAX_HISTORY_LIMIT, repository.lastLimit);
    }

    @Test
    void historyDefaultsWhenLimitMissing() {
        controller.listRuns(TOKEN, null);
        assertEquals(RetrievalInspectionService.DEFAULT_HISTORY_LIMIT, repository.lastLimit);
    }

    @Test
    void unweightedRunReportsWeightedFalse() {
        RetrievalInspectionResponse response = controller.inspectRun(TOKEN, "run-2");
        assertFalse(response.isWeighted());
    }

    /** Deterministic in-memory repository; no clock, no randomness. */
    private static final class InMemoryRepository implements RetrievalInspectionRepository {

        private final Map<String, List<RankedSlotView>> runs = new LinkedHashMap<>();
        private int readCount;
        private int lastLimit;

        void put(String runId, List<RankedSlotView> slots) {
            runs.put(runId, slots);
        }

        @Override
        public Optional<List<RankedSlotView>> findRankedSlots(String runId) {
            readCount++;
            return Optional.ofNullable(runs.get(runId));
        }

        @Override
        public List<String> findRecentRunIds(int limit) {
            readCount++;
            lastLimit = limit;
            List<String> ids = new ArrayList<>(runs.keySet());
            ids.sort((a, b) -> b.compareTo(a));
            return ids.subList(0, Math.min(limit, ids.size()));
        }
    }
}
