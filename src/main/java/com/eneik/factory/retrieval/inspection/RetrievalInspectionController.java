package com.eneik.factory.retrieval.inspection;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * HTTP-facing controller for the retrieval inspection slice.
 *
 * <p>The controller is deliberately framework-agnostic: it exposes plain methods that a
 * servlet or router adapter can bind to, which keeps the slice testable without a running
 * container. Authentication is checked first, before the service is invoked, so an
 * unauthenticated caller never causes run data to be read.</p>
 */
public class RetrievalInspectionController {

    private final RetrievalInspectionService service;
    private final Supplier<Boolean> authenticationCheck;

    public RetrievalInspectionController(RetrievalInspectionService service, Supplier<Boolean> authenticationCheck) {
        this.service = Objects.requireNonNull(service, "service");
        this.authenticationCheck = Objects.requireNonNull(authenticationCheck, "authenticationCheck");
    }

    /**
     * GET /api/runs/{runId}/retrieval
     */
    public ApiResponse<RunInspectionResponse> getRunInspection(String runId) {
        if (!isAuthenticated()) {
            return ApiResponse.error(401, "UNAUTHENTICATED", "Authentication required");
        }
        try {
            return ApiResponse.ok(service.inspectRun(runId));
        } catch (RunNotFoundException e) {
            return ApiResponse.error(404, "RUN_NOT_FOUND", e.getMessage());
        } catch (IllegalArgumentException e) {
            return ApiResponse.error(400, "INVALID_REQUEST", e.getMessage());
        }
    }

    /**
     * GET /api/runs?limit={limit}
     */
    public ApiResponse<List<String>> getRecentRuns(Integer limit) {
        if (!isAuthenticated()) {
            return ApiResponse.error(401, "UNAUTHENTICATED", "Authentication required");
        }
        try {
            return ApiResponse.ok(service.recentRuns(limit));
        } catch (IllegalArgumentException e) {
            return ApiResponse.error(400, "INVALID_REQUEST", e.getMessage());
        }
    }

    private boolean isAuthenticated() {
        return Boolean.TRUE.equals(authenticationCheck.get());
    }

    /**
     * Minimal transport-neutral response envelope.
     */
    public static final class ApiResponse<T> {

        private final int status;
        private final T body;
        private final Map<String, String> error;

        private ApiResponse(int status, T body, Map<String, String> error) {
            this.status = status;
            this.body = body;
            this.error = error;
        }

        public static <T> ApiResponse<T> ok(T body) {
            return new ApiResponse<>(200, body, null);
        }

        public static <T> ApiResponse<T> error(int status, String code, String message) {
            Map<String, String> error = new LinkedHashMap<>();
            error.put("code", code);
            error.put("message", message);
            return new ApiResponse<>(status, null, error);
        }

        public int getStatus() {
            return status;
        }

        public T getBody() {
            return body;
        }

        public Map<String, String> getError() {
            return error;
        }
    }
}
