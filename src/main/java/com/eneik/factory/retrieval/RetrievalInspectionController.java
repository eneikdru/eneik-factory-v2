package com.eneik.factory.retrieval;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Transport-agnostic controller for the retrieval inspection endpoint.
 *
 * <p>It returns plain maps so the slice stays framework-free; a thin HTTP
 * adapter can serialise them directly. The response envelope and error shape
 * follow docs/architecture/adr-002-runtime-contract.md.
 *
 * <p>Authentication is evaluated first, before any repository access.
 */
public final class RetrievalInspectionController {

    public static final int MAX_HISTORY_LIMIT = 200;

    private final RetrievalInspectionService service;
    private final Authenticator authenticator;

    public RetrievalInspectionController(RetrievalInspectionService service, Authenticator authenticator) {
        this.service = service;
        this.authenticator = authenticator;
    }

    /**
     * GET /api/retrieval/runs/{runId}
     */
    public ApiResponse getRun(String authorizationHeader, String runId) {
        if (!authenticator.isAuthenticated(authorizationHeader)) {
            return ApiResponse.error(401, "UNAUTHENTICATED", "authentication required");
        }
        try {
            RetrievalRun run = service.getRun(runId);
            return ApiResponse.ok(toRunPayload(run));
        } catch (RetrievalRunNotFoundException e) {
            return ApiResponse.error(404, "RUN_NOT_FOUND", "retrieval run not found");
        } catch (IllegalArgumentException e) {
            return ApiResponse.error(400, "INVALID_REQUEST", e.getMessage());
        }
    }

    /**
     * GET /api/retrieval/runs?limit={limit}
     */
    public ApiResponse getHistory(String authorizationHeader, Integer limit) {
        if (!authenticator.isAuthenticated(authorizationHeader)) {
            return ApiResponse.error(401, "UNAUTHENTICATED", "authentication required");
        }
        int effectiveLimit = limit == null ? 20 : limit;
        if (effectiveLimit <= 0 || effectiveLimit > MAX_HISTORY_LIMIT) {
            return ApiResponse.error(400, "INVALID_REQUEST",
                    "limit must be between 1 and " + MAX_HISTORY_LIMIT);
        }
        List<Map<String, Object>> items = new ArrayList<>();
        for (RetrievalRun run : service.getHistory(effectiveLimit)) {
            items.add(toRunPayload(run));
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("items", items);
        payload.put("limit", effectiveLimit);
        return ApiResponse.ok(payload);
    }

    private static Map<String, Object> toRunPayload(RetrievalRun run) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("runId", run.getRunId());
        payload.put("rankedAt", run.getRankedAt().toString());
        payload.put("tieBreakDescription", run.getTieBreakDescription());
        List<Map<String, Object>> slots = new ArrayList<>();
        for (RankedSlot slot : run.getSlots()) {
            Map<String, Object> slotPayload = new LinkedHashMap<>();
            slotPayload.put("slotIndex", slot.getSlotIndex());
            slotPayload.put("entityId", slot.getEntityId());
            slotPayload.put("effectiveWeight", slot.getEffectiveWeight());
            slotPayload.put("baseWeight", slot.getBaseWeight());
            slotPayload.put("tier", slot.getTier());
            slots.add(slotPayload);
        }
        payload.put("slots", slots);
        return payload;
    }
}
