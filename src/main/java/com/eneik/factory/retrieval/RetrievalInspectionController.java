package com.eneik.factory.retrieval;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * HTTP-facing controller for the retrieval inspection slice.
 *
 * <p>Framework-agnostic on purpose: the methods return plain values and throw
 * typed exceptions, so the same class can be bound to any HTTP adapter and is
 * directly unit-testable. The adapter is responsible for translating the
 * returned values into JSON and the thrown exceptions into status codes.
 *
 * <p>Authentication is enforced before any repository access: an
 * unauthenticated caller never reaches {@link RetrievalInspectionService}.
 */
public final class RetrievalInspectionController {

    private final RetrievalInspectionService service;
    private final CallerAuthenticator authenticator;

    public RetrievalInspectionController(
            RetrievalInspectionService service, CallerAuthenticator authenticator) {
        this.service = Objects.requireNonNull(service, "service");
        this.authenticator = Objects.requireNonNull(authenticator, "authenticator");
    }

    /**
     * GET /api/retrieval/runs/{runId}
     *
     * @throws AccessDeniedException when the caller is not authenticated
     * @throws RunNotFoundException  when the run id is unknown
     */
    public RetrievalInspectionResponse inspectRun(String callerToken, String runId) {
        requireAuthenticated(callerToken);
        return service.inspect(runId);
    }

    /**
     * GET /api/retrieval/runs?limit=N
     *
     * @throws AccessDeniedException when the caller is not authenticated
     */
    public List<String> listRuns(String callerToken, Integer limit) {
        requireAuthenticated(callerToken);
        return service.history(limit);
    }

    private void requireAuthenticated(String callerToken) {
        if (!authenticator.isAuthenticated(callerToken)) {
            throw new AccessDeniedException();
        }
    }

    /** Minimal authentication port; the adapter supplies the real implementation. */
    public interface CallerAuthenticator {
        boolean isAuthenticated(String callerToken);
    }

    /** Raised when the caller is not authenticated; mapped to HTTP 401. */
    public static final class AccessDeniedException extends RuntimeException {
        public AccessDeniedException() {
            super("access denied");
        }
    }

    /** Raised when the run id is malformed; mapped to HTTP 400. */
    public static final class BadRequestException extends RuntimeException {
        public BadRequestException(String message) {
            super(message);
        }
    }

    /**
     * Translates a thrown exception into the contract-conformant error body.
     * Kept here so the adapter has a single mapping table to bind to.
     */
    public static Map<String, Object> errorBody(RuntimeException error) {
        if (error instanceof AccessDeniedException) {
            return Map.of("error", "access_denied", "message", error.getMessage());
        }
        if (error instanceof RunNotFoundException notFound) {
            return Map.of(
                    "error", "run_not_found",
                    "message", error.getMessage(),
                    "runId", notFound.getRunId());
        }
        if (error instanceof IllegalArgumentException) {
            return Map.of("error", "bad_request", "message", error.getMessage());
        }
        return Map.of("error", "internal_error", "message", "unexpected failure");
    }
}
