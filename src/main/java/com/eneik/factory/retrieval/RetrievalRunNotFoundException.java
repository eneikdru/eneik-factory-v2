package com.eneik.factory.retrieval;

/**
 * Raised when a run id is well-formed but no such run exists.
 *
 * <p>Mapped to a 404-range response by the controller; the message never
 * echoes internal state beyond the requested id.
 */
public class RetrievalRunNotFoundException extends RuntimeException {

    private final String runId;

    public RetrievalRunNotFoundException(String runId) {
        super("retrieval run not found: " + runId);
        this.runId = runId;
    }

    public String getRunId() {
        return runId;
    }
}
