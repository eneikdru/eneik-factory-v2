package com.eneik.factory.retrieval.inspection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class RetrievalInspectionControllerTest {

    private static final class StubRepository implements RunInspectionRepository {

        private final List<RankedSlotView> slots;
        private final List<String> runIds;
        private final AtomicInteger reads = new AtomicInteger();

        StubRepository(List<RankedSlotView> slots, List<String> runIds) {
            this.slots = slots;
            this.runIds = runIds;
        }

        @Override
        public Optional<List<RankedSlotView>> findRankedSlots(String runId) {
            reads.incrementAndGet();
            return slots == null ? Optional.empty() : Optional.of(slots);
        }

        @Override
        public List<String> findRecentRunIds(int limit) {
            reads.incrementAndGet();
            return runIds;
        }

        int readCount() {
            return reads.get();
        }
    }

    private static RetrievalInspectionController controller(StubRepository repository, boolean authenticated) {
        RetrievalInspectionService service = new RetrievalInspectionService(repository);
        return new RetrievalInspectionController(service, () -> authenticated);
    }

    @Test
    void returnsRankedSlotsForExistingRun() {
        StubRepository repository = new StubRepository(
                List.of(new RankedSlotView(1, "ENT-001", "SLOT-00", 8.0d, "T3")), List.of());
        RetrievalInspectionController controller = controller(repository, true);

        RetrievalInspectionController.ApiResponse<RunInspectionResponse> response =
                controller.getRunInspection("run-1");

        assertEquals(200, response.getStatus());
        assertNotNull(response.getBody());
        assertEquals("run-1", response.getBody().getRunId());
        assertEquals(RetrievalInspectionService.TIE_BREAK_DESCRIPTION, response.getBody().getTieBreak());
        assertEquals(1, response.getBody().getSlots().size());
        assertEquals(8.0d, response.getBody().getSlots().get(0).getEffectiveWeight(), 1e-9);
    }

    @Test
    void returns404ForUnknownRun() {
        StubRepository repository = new StubRepository(null, List.of());
        RetrievalInspectionController controller = controller(repository, true);

        RetrievalInspectionController.ApiResponse<RunInspectionResponse> response =
                controller.getRunInspection("missing");

        assertEquals(404, response.getStatus());
        assertNull(response.getBody());
        assertNotNull(response.getError());
        assertEquals("RUN_NOT_FOUND", response.getError().get("code"));
    }

    @Test
    void deniesUnauthenticatedCallerBeforeReadingRunData() {
        StubRepository repository = new StubRepository(
                List.of(new RankedSlotView(1, "ENT-001", "SLOT-00", 8.0d, "T3")), List.of());
        RetrievalInspectionController controller = controller(repository, false);

        RetrievalInspectionController.ApiResponse<RunInspectionResponse> response =
                controller.getRunInspection("run-1");

        assertEquals(401, response.getStatus());
        assertEquals("UNAUTHENTICATED", response.getError().get("code"));
        assertEquals(0, repository.readCount());
    }

    @Test
    void deniesUnauthenticatedHistoryCallerBeforeReadingRunData() {
        StubRepository repository = new StubRepository(List.of(), List.of("run-1"));
        RetrievalInspectionController controller = controller(repository, false);

        RetrievalInspectionController.ApiResponse<List<String>> response = controller.getRecentRuns(5);

        assertEquals(401, response.getStatus());
        assertEquals(0, repository.readCount());
    }

    @Test
    void historyReturnsAtMostRequestedLimitInStableOrder() {
        StubRepository repository = new StubRepository(List.of(), List.of("run-c", "run-b", "run-a"));
        RetrievalInspectionController controller = controller(repository, true);

        RetrievalInspectionController.ApiResponse<List<String>> response = controller.getRecentRuns(2);

        assertEquals(200, response.getStatus());
        assertEquals(List.of("run-c", "run-b"), response.getBody());
    }

    @Test
    void historyRejectsInvalidLimit() {
        StubRepository repository = new StubRepository(List.of(), List.of());
        RetrievalInspectionController controller = controller(repository, true);

        RetrievalInspectionController.ApiResponse<List<String>> response = controller.getRecentRuns(0);

        assertEquals(400, response.getStatus());
        assertEquals("INVALID_REQUEST", response.getError().get("code"));
    }
}
