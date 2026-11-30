package com.eneik.factory.retrieval;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Backend entry point for retrieval inspection.
 *
 * <p>Authorization is checked before any run data is read: an unauthenticated
 * caller receives {@link Response#unauthorized()} without the repository being
 * touched. An unknown run id yields a 404-range response, never an empty 200.
 */
public final class RetrievalInspectionController {

    /** Minimal HTTP-shaped response so the contract is explicit and testable. */
    public static final class Response {
        private final int status;
        private final Object body;

        private Response(int status, Object body) {
            this.status = status;
            this.body = body;
        }

        public int getStatus() {
            return status;
        }

        public Object getBody() {
            return body;
        }

        static Response ok(Object body) {
            return new Response(200, body);
        }

        static Response unauthorized() {
            return new Response(401, Map.of("error", "unauthenticated"));
        }

        static Response notFound(String runId) {
            return new Response(404, Map.of("error", "run_not_found", "runId", runId));
        }

        static Response badRequest(String message) {
            return new Response(400, Map.of("error", "bad_request", "message", message));
        }
    }

    private final RetrievalInspectionRepository repository;

    public RetrievalInspectionController(RetrievalInspectionRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    /** GET /api/runs/{runId}/retrieval */
    public Response inspectRun(String runId, boolean authenticated) {
        if (!authenticated) {
            return Response.unauthorized();
        }
        if (runId == null || runId.isBlank()) {
            return Response.badRequest("runId is required");
        }
        Optional<RetrievalInspection> found = repository.findByRunId(runId);
        if (found.isEmpty()) {
            return Response.notFound(runId);
        }
        RetrievalInspection inspection = found.get();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("runId", inspection.getRunId());
        body.put("tieBreak", inspection.getTieBreak());
        List<Map<String, Object>> slots = new ArrayList<>();
        for (RetrievalSlot slot : inspection.getSlots()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("rank", slot.getRank());
            item.put("entityCode", slot.getEntityCode());
            item.put("weight", slot.getWeight());
            item.put("tier", slot.getTier());
            slots.add(item);
        }
        body.put("slots", slots);
        return Response.ok(body);
    }

    /** GET /api/runs?limit=N */
    public Response history(int limit, boolean authenticated) {
        if (!authenticated) {
            return Response.unauthorized();
        }
        if (limit <= 0) {
            return Response.badRequest("limit must be positive");
        }
        List<String> runIds = repository.recentRunIds(limit);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("limit", limit);
        body.put("runIds", runIds);
        return Response.ok(body);
    }
}
