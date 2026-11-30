package com.eneik.factory.retrieval;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * HTTP-facing entry point for retrieval inspection.
 *
 * <p>Authentication is evaluated before any run data is read: an unauthenticated
 * caller receives a 401-range response and the service is never invoked.</p>
 */
public class RetrievalInspectionController {

    public static final int STATUS_OK = 200;
    public static final int STATUS_UNAUTHORIZED = 401;
    public static final int STATUS_NOT_FOUND = 404;
    public static final int STATUS_BAD_REQUEST = 400;

    private final RetrievalInspectionService service;

    public RetrievalInspectionController(RetrievalInspectionService service) {
        this.service = Objects.requireNonNull(service, "service");
    }

    /**
     * Handles {@code GET /api/retrieval/runs/{runId}}.
     */
    public ApiResponse inspectRun(String runId, String authorizationHeader) {
        if (!isAuthenticated(authorizationHeader)) {
            return ApiResponse.error(STATUS_UNAUTHORIZED, "UNAUTHENTICATED",
                    "Authentication is required to inspect retrieval runs");
        }
        if (runId == null || runId.isBlank()) {
            return ApiResponse.error(STATUS_BAD_REQUEST, "INVALID_RUN_ID",
                    "A non-blank run id is required");
        }
        try {
            return ApiResponse.ok(service.inspect(runId));
        } catch (RetrievalRunNotFoundException notFound) {
            return ApiResponse.error(STATUS_NOT_FOUND, "RUN_NOT_FOUND",
                    "No retrieval run exists for the requested id");
        }
    }

    /**
     * Handles {@code GET /api/retrieval/runs?limit=N}.
     */
    public ApiResponse listRuns(Integer limit, String authorizationHeader) {
        if (!isAuthenticated(authorizationHeader)) {
            return ApiResponse.error(STATUS_UNAUTHORIZED, "UNAUTHENTICATED",
                    "Authentication is required to inspect retrieval runs");
        }
        int effectiveLimit = limit == null ? RetrievalInspectionService.MAX_HISTORY_LIMIT : limit;
        if (effectiveLimit < 0) {
            return ApiResponse.error(STATUS_BAD_REQUEST, "INVALID_LIMIT",
                    "limit must be zero or greater");
        }
        List<String> runIds = service.history(effectiveLimit);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("limit", effectiveLimit);
        payload.put("runIds", runIds);
        return ApiResponse.ok(payload);
    }

    private static boolean isAuthenticated(String authorizationHeader) {
        return authorizationHeader != null
                && !authorizationHeader.isBlank()
                && authorizationHeader.regionMatches(true, 0, "Bearer ", 0, 7)
                && authorizationHeader.length() > 7;
    }

    /** Minimal contract-conformant response envelope. */
    public static final class ApiResponse {

        private final int status;
        private final Map<String, Object> body;

        private ApiResponse(int status, Map<String, Object> body) {
            this.status = status;
            this.body = body;
        }

        public static ApiResponse ok(Map<String, Object> payload) {
            return new ApiResponse(STATUS_OK, payload);
        }

        public static ApiResponse error(int status, String code, String message) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("code", code);
            body.put("message", message);
            return new ApiResponse(status, body);
        }

        public int getStatus() {
            return status;
        }

        public Map<String, Object> getBody() {
            return body;
        }
    }
}
