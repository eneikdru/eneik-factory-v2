package com.eneik.factory.retrieval.inspection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class RetrievalInspectionServiceTest {

    private static final class StubRepository implements RunInspectionRepository {

        private final List<RankedSlotView> slots;
        private final List<String> runIds;
        private int findRankedSlotsCalls;

        StubRepository(List<RankedSlotView> slots, List<String> runIds) {
            this.slots = slots;
            this.runIds = runIds;
        }

        @Override
        public Optional<List<RankedSlotView>> findRankedSlots(String runId) {
            findRankedSlotsCalls++;
            if (slots == null) {
                return Optional.empty();
            }
            return Optional.of(slots);
        }

        @Override
        public List<String> findRecentRunIds(int limit) {
            List<String> result = new ArrayList<>();
            for (String id : runIds) {
                if (result.size() >= limit) {
                    break;
                }
                result.add(id);
            }
            return result;
        }
    }

    @Test
    void inspectRunReturnsRankedSlotsWithWeightsAndTieBreak() {
        List<RankedSlotView> slots = List.of(
                new RankedSlotView(1, "ENT-001", "SLOT-00", 8.0d, "T3"),
                new RankedSlotView(2, "ENT-002", "SLOT-01", 5.0d, "T3"),
                new RankedSlotView(3, "ENT-003", "SLOT-02", 1.0d, "T1"));
        RetrievalInspectionService service =
                new RetrievalInspectionService(new StubRepository(slots, List.of()));

        RunInspectionResponse response = service.inspectRun("run-1");

        assertEquals("run-1", response.getRunId());
        assertEquals(RetrievalInspectionService.TIE_BREAK_DESCRIPTION, response.getTieBreak());
        assertEquals(3, response.getSlots().size());
        assertEquals(1, response.getSlots().get(0).getRank());
        assertEquals("ENT-001", response.getSlots().get(0).getEntityCode());
        assertEquals(8.0d, response.getSlots().get(0).getEffectiveWeight(), 1e-9);
        assertEquals("T3", response.getSlots().get(0).getTier());
    }

    @Test
    void inspectRunThrowsNotFoundForUnknownRun() {
        RetrievalInspectionService service =
                new RetrievalInspectionService(new StubRepository(null, List.of()));

        RunNotFoundException error = assertThrows(RunNotFoundException.class, () -> service.inspectRun("missing"));

        assertEquals("missing", error.getRunId());
    }

    @Test
    void inspectRunRejectsBlankRunId() {
        RetrievalInspectionService service =
                new RetrievalInspectionService(new StubRepository(List.of(), List.of()));

        assertThrows(IllegalArgumentException.class, () -> service.inspectRun("  "));
    }

    @Test
    void recentRunsHonoursLimitAndKeepsStableOrder() {
        List<String> runIds = List.of("run-c", "run-b", "run-a");
        RetrievalInspectionService service =
                new RetrievalInspectionService(new StubRepository(List.of(), runIds));

        List<String> result = service.recentRuns(2);

        assertEquals(List.of("run-c", "run-b"), result);
    }

    @Test
    void recentRunsUsesDefaultLimitWhenNull() {
        List<String> runIds = new ArrayList<>();
        for (int i = 0; i < RetrievalInspectionService.DEFAULT_HISTORY_LIMIT + 5; i++) {
            runIds.add("run-" + i);
        }
        RetrievalInspectionService service =
                new RetrievalInspectionService(new StubRepository(List.of(), runIds));

        List<String> result = service.recentRuns(null);

        assertEquals(RetrievalInspectionService.DEFAULT_HISTORY_LIMIT, result.size());
    }

    @Test
    void recentRunsRejectsNonPositiveLimit() {
        RetrievalInspectionService service =
                new RetrievalInspectionService(new StubRepository(List.of(), List.of()));

        assertThrows(IllegalArgumentException.class, () -> service.recentRuns(0));
    }

    @Test
    void recentRunsCapsAtMaximumLimit() {
        List<String> runIds = new ArrayList<>();
        for (int i = 0; i < RetrievalInspectionService.MAX_HISTORY_LIMIT + 10; i++) {
            runIds.add("run-" + i);
        }
        RetrievalInspectionService service =
                new RetrievalInspectionService(new StubRepository(List.of(), runIds));

        List<String> result = service.recentRuns(10_000);

        assertTrue(result.size() <= RetrievalInspectionService.MAX_HISTORY_LIMIT);
    }
}
