package com.eneik.inspector;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.factory.retrieval.RunRankedSlotRepository;
import com.eneik.factory.v2.persistence.RunHistoryStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class RetrievalInspectionControllerTest {

    private static final String TIE_BREAK =
            "effectiveWeight DESC, then entityCode ASC, then slotCode ASC";

    private static RunRankedSlotRepository slotsRepo(Optional<List<RunRankedSlotRepository.RankedSlot>> result,
                                                      AtomicInteger calls) {
        return new RunRankedSlotRepository() {
            @Override
            public Optional<List<RunRankedSlotRepository.RankedSlot>> findRankedSlots(String runId) {
                calls.incrementAndGet();
                return result;
            }

            @Override
            public String tieBreakDescription() {
                return TIE_BREAK;
            }
        };
    }

    private static RunHistoryStore historyStore(List<RunHistoryStore.RunSummary> runs, AtomicInteger calls) {
        return limit -> {
            calls.incrementAndGet();
            List<RunHistoryStore.RunSummary> out = new ArrayList<>();
            for (RunHistoryStore.RunSummary run : runs) {
                if (out.size() >= limit) {
                    break;
                }
                out.add(run);
            }
            return out;
        };
    }

    @Test
    void returnsRankedSlotsWithWeightsAndTieBreakDescription() {
        List<RunRankedSlotRepository.RankedSlot> slots = List.of(
                new RunRankedSlotRepository.RankedSlot("ENT-001", "SLOT-00", "T3", 5.0, 7.5),
                new RunRankedSlotRepository.RankedSlot("ENT-002", "SLOT-01", "T2", 2.5, 3.0));
        RetrievalInspectionController controller = new RetrievalInspectionController(
                slotsRepo(Optional.of(slots), new AtomicInteger()),
                historyStore(List.of(), new AtomicInteger()),
                () -> true);

        RetrievalInspectionController.Response response = controller.getRankedSlots("run-1");

        assertEquals(200, response.getStatus());
        RunRankedSlotsResponse body = assertInstanceOf(RunRankedSlotsResponse.class, response.getBody());
        assertEquals("run-1", body.getRunId());
        assertEquals(TIE_BREAK, body.getTieBreakDescription());
        assertEquals(2, body.getSlots().size());
        assertEquals(1, body.getSlots().get(0).getRank());
        assertEquals("ENT-001", body.getSlots().get(0).getEntityCode());
        assertEquals(7.5, body.getSlots().get(0).getEffectiveWeight(), 1e-9);
        assertEquals(2, body.getSlots().get(1).getRank());
    }

    @Test
    void unknownRunReturns404() {
        RetrievalInspectionController controller = new RetrievalInspectionController(
                slotsRepo(Optional.empty(), new AtomicInteger()),
                historyStore(List.of(), new AtomicInteger()),
                () -> true);

        RetrievalInspectionController.Response response = controller.getRankedSlots("missing");

        assertEquals(404, response.getStatus());
        Map<?, ?> body = assertInstanceOf(Map.class, response.getBody());
        assertEquals("RUN_NOT_FOUND", body.get("code"));
    }

    @Test
    void unauthenticatedCallerIsRejectedBeforeAnyRead() {
        AtomicInteger slotCalls = new AtomicInteger();
        AtomicInteger historyCalls = new AtomicInteger();
        RetrievalInspectionController controller = new RetrievalInspectionController(
                slotsRepo(Optional.of(List.of()), slotCalls),
                historyStore(List.of(), historyCalls),
                () -> false);

        assertEquals(401, controller.getRankedSlots("run-1").getStatus());
        assertEquals(401, controller.listRuns(null).getStatus());
        assertEquals(0, slotCalls.get());
        assertEquals(0, historyCalls.get());
    }

    @Test
    void historyRespectsLimitAndKeepsStableOrder() {
        List<RunHistoryStore.RunSummary> runs = List.of(
                new RunHistoryStore.RunSummary("run-b", "DONE", Instant.parse("2026-01-02T00:00:00Z")),
                new RunHistoryStore.RunSummary("run-a", "DONE", Instant.parse("2026-01-02T00:00:00Z")),
                new RunHistoryStore.RunSummary("run-c", "RUNNING", Instant.parse("2026-01-01T00:00:00Z")));
        RetrievalInspectionController controller = new RetrievalInspectionController(
                slotsRepo(Optional.empty(), new AtomicInteger()),
                historyStore(runs, new AtomicInteger()),
                () -> true);

        RetrievalInspectionController.Response response = controller.listRuns("2");

        assertEquals(200, response.getStatus());
        Map<?, ?> body = assertInstanceOf(Map.class, response.getBody());
        List<?> returned = assertInstanceOf(List.class, body.get("runs"));
        assertEquals(2, returned.size());
        assertEquals("run-b", ((RunSummaryView) returned.get(0)).getRunId());
        assertEquals("run-a", ((RunSummaryView) returned.get(1)).getRunId());
    }

    @Test
    void invalidLimitReturns400() {
        RetrievalInspectionController controller = new RetrievalInspectionController(
                slotsRepo(Optional.empty(), new AtomicInteger()),
                historyStore(List.of(), new AtomicInteger()),
                () -> true);

        RetrievalInspectionController.Response response = controller.listRuns("0");

        assertEquals(400, response.getStatus());
        Map<?, ?> body = assertInstanceOf(Map.class, response.getBody());
        assertEquals("INVALID_LIMIT", body.get("code"));
        assertTrue(((String) body.get("message")).contains("limit"));
    }
}
