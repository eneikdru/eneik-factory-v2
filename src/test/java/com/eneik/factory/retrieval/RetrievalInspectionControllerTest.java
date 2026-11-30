package com.eneik.factory.retrieval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RetrievalInspectionControllerTest {

    private static final String TOKEN = "test-token";
    private static final String AUTH = "Bearer " + TOKEN;

    private InMemoryRetrievalRunRepository repository;
    private RetrievalInspectionController controller;

    @BeforeEach
    void setUp() {
        repository = new InMemoryRetrievalRunRepository();
        RetrievalInspectionService service = new RetrievalInspectionService(repository);
        controller = new RetrievalInspectionController(service, new BearerTokenAuthenticator(TOKEN));
    }

    private static RetrievalRun run(String id, String rankedAt, String tieBreak) {
        return new RetrievalRun(id, Instant.parse(rankedAt), tieBreak, List.of(
                new RankedSlot(0, "ENT-001", 8.0, 5.0, "T3"),
                new RankedSlot(1, "ENT-002", 4.0, 2.5, "T2"),
                new RankedSlot(2, "ENT-003", 1.5, 1.0, "T1")));
    }

    @Test
    void returnsRankedSlotsWithWeightsAndTieBreak() {
        repository.save(run("run-1", "2026-01-01T00:00:00Z", "effectiveWeight desc, entityId asc"));

        ApiResponse response = controller.getRun(AUTH, "run-1");

        assertEquals(200, response.getStatus());
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) response.getBody().get("data");
        assertEquals("run-1", data.get("runId"));
        assertEquals("effectiveWeight desc, entityId asc", data.get("tieBreakDescription"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> slots = (List<Map<String, Object>>) data.get("slots");
        assertEquals(3, slots.size());
        assertEquals("ENT-001", slots.get(0).get("entityId"));
        assertEquals(8.0, ((Number) slots.get(0).get("effectiveWeight")).doubleValue(), 1e-9);
        assertEquals(5.0, ((Number) slots.get(0).get("baseWeight")).doubleValue(), 1e-9);
        assertEquals("T3", slots.get(0).get("tier"));
    }

    @Test
    void unknownRunReturns404ContractResponse() {
        ApiResponse response = controller.getRun(AUTH, "missing");

        assertEquals(404, response.getStatus());
        @SuppressWarnings("unchecked")
        Map<String, Object> error = (Map<String, Object>) response.getBody().get("error");
        assertEquals("RUN_NOT_FOUND", error.get("code"));
        assertNotNull(error.get("message"));
    }

    @Test
    void unauthenticatedCallerIsDeniedBeforeAnyRead() {
        repository.save(run("run-1", "2026-01-01T00:00:00Z", "tie"));
        RetrievalRunRepository spy = new RetrievalRunRepository() {
            @Override
            public java.util.Optional<RetrievalRun> findById(String runId) {
                throw new AssertionError("repository must not be read for unauthenticated caller");
            }

            @Override
            public List<RetrievalRun> findHistory(int limit) {
                throw new AssertionError("repository must not be read for unauthenticated caller");
            }
        };
        RetrievalInspectionController guarded =
                new RetrievalInspectionController(new RetrievalInspectionService(spy),
                        new BearerTokenAuthenticator(TOKEN));

        assertEquals(401, guarded.getRun(null, "run-1").getStatus());
        assertEquals(401, guarded.getRun("Bearer wrong", "run-1").getStatus());
        assertEquals(401, guarded.getHistory(null, 10).getStatus());
    }

    @Test
    void historyHonoursLimitAndStableSort() {
        repository.save(run("run-b", "2026-01-02T00:00:00Z", "tie"));
        repository.save(run("run-a", "2026-01-02T00:00:00Z", "tie"));
        repository.save(run("run-c", "2026-01-01T00:00:00Z", "tie"));

        ApiResponse response = controller.getHistory(AUTH, 2);

        assertEquals(200, response.getStatus());
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) response.getBody().get("data");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) data.get("items");
        assertEquals(2, items.size());
        assertEquals("run-a", items.get(0).get("runId"));
        assertEquals("run-b", items.get(1).get("runId"));
    }

    @Test
    void historyRejectsOutOfRangeLimit() {
        assertEquals(400, controller.getHistory(AUTH, 0).getStatus());
        assertEquals(400, controller.getHistory(AUTH, RetrievalInspectionController.MAX_HISTORY_LIMIT + 1).getStatus());
    }

    @Test
    void historyDefaultsToTwentyWhenLimitOmitted() {
        for (int i = 0; i < 25; i++) {
            repository.save(run("run-" + i, "2026-01-01T00:00:00Z", "tie"));
        }

        ApiResponse response = controller.getHistory(AUTH, null);

        assertEquals(200, response.getStatus());
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) response.getBody().get("data");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) data.get("items");
        assertEquals(20, items.size());
        assertEquals(20, data.get("limit"));
        assertFalse(items.isEmpty());
        assertTrue(items.get(0).containsKey("runId"));
    }
}
