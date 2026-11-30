package com.eneik.factory.retrieval;

/**
 * Raised when a retrieval run id is queried but no such run exists.
 *
 * <p>Mapped to a 404-range contract response by the inspection controller so the
 * caller can distinguish "no such run" from a genuine server fault.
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
