package com.eneik.inspector;

import com.eneik.factory.retrieval.RunRankedSlotRepository;
import com.eneik.factory.v2.persistence.RunHistoryStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Read-only inspection endpoints for retrieval results and run history.
 *
 * <p>The controller is deliberately framework-agnostic: it returns plain
 * {@link Response} values so the HTTP binding can be added by the surrounding
 * application without changing the contract. Authentication is evaluated
 * before any repository call, so an unauthenticated caller cannot learn
 * whether a run exists.</p>
 */
public final class RetrievalInspectionController {

    private final RunRankedSlotRepository rankedSlotRepository;
    private final RunHistoryStore runHistoryStore;
    private final Supplier<Boolean> authenticatedSupplier;

    public RetrievalInspectionController(
            RunRankedSlotRepository rankedSlotRepository,
            RunHistoryStore runHistoryStore,
            Supplier<Boolean> authenticatedSupplier) {
        this.rankedSlotRepository = rankedSlotRepository;
        this.runHistoryStore = runHistoryStore;
        this.authenticatedSupplier = authenticatedSupplier;
    }

    /**
     * Handles {@code GET /api/inspector/runs/{runId}/ranked-slots}.
     */
    public Response getRankedSlots(String runId) {
        if (!isAuthenticated()) {
            return Response.error(401, "UNAUTHENTICATED", "Authentication required");
        }
        if (runId == null || runId.isBlank()) {
            return Response.error(400, "INVALID_RUN_ID", "runId must not be blank");
        }
        Optional<List<RunRankedSlotRepository.RankedSlot>> found =
                rankedSlotRepository.findRankedSlots(runId);
        if (found.isEmpty()) {
            return Response.error(404, "RUN_NOT_FOUND", "No run with id " + runId);
        }
        List<RankedSlotView> views = new ArrayList<>();
        int rank = 1;
        for (RunRankedSlotRepository.RankedSlot slot : found.get()) {
            views.add(new RankedSlotView(
                    rank++,
                    slot.getEntityCode(),
                    slot.getSlotCode(),
                    slot.getTier(),
                    slot.getBaseWeight(),
                    slot.getEffectiveWeight()));
        }
        RunRankedSlotsResponse body = new RunRankedSlotsResponse(
                runId, rankedSlotRepository.tieBreakDescription(), views);
        return Response.ok(body);
    }

    /**
     * Handles {@code GET /api/inspector/runs?limit=N}.
     */
    public Response listRuns(String rawLimit) {
        if (!isAuthenticated()) {
            return Response.error(401, "UNAUTHENTICATED", "Authentication required");
        }
        RunHistoryQuery query;
        try {
            query = RunHistoryQuery.fromRawLimit(rawLimit);
        } catch (IllegalArgumentException ex) {
            return Response.error(400, "INVALID_LIMIT", ex.getMessage());
        }
        List<RunSummaryView> views = new ArrayList<>();
        for (RunHistoryStore.RunSummary run : runHistoryStore.findRecentRuns(query.getLimit())) {
            views.add(new RunSummaryView(run.getRunId(), run.getStatus(), run.getCreatedAt()));
        }
        return Response.ok(Map.of("runs", views));
    }

    private boolean isAuthenticated() {
        Boolean value = authenticatedSupplier.get();
        return Boolean.TRUE.equals(value);
    }

    /**
     * Minimal response envelope so the controller stays transport-agnostic.
     */
    public static final class Response {

        private final int status;
        private final Object body;

        private Response(int status, Object body) {
            this.status = status;
            this.body = body;
        }

        public static Response ok(Object body) {
            return new Response(200, body);
        }

        public static Response error(int status, String code, String message) {
            return new Response(status, Map.of("code", code, "message", message));
        }

        public int getStatus() {
            return status;
        }

        public Object getBody() {
            return body;
        }
    }
}
