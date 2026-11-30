package com.eneik.factory.retrieval;

/**
 * Raised when a retrieval run id is not known to the system.
 *
 * <p>Mapped to HTTP 404 by the controller. The message carries the run id so
 * the operator can correlate the failure with their request.
 */
public final class RunNotFoundException extends RuntimeException {

    private final String runId;

    public RunNotFoundException(String runId) {
        super("retrieval run not found: " + runId);
        this.runId = runId;
    }

    public String getRunId() {
        return runId;
    }
}
