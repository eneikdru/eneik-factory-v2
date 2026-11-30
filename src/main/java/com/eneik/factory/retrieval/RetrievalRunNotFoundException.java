package com.eneik.factory.retrieval;

/**
 * Raised when a retrieval run id is queried but no such run exists.
 *
 * <p>Maps to a 404-range contract response at the API boundary; the message
 * carries the requested run id so the failure is diagnosable from logs alone.
 */
public class RetrievalRunNotFoundException extends RuntimeException {

    private final long runId;

    public RetrievalRunNotFoundException(long runId) {
        super("retrieval run not found: " + runId);
        this.runId = runId;
    }

    public long runId() {
        return runId;
    }
}
