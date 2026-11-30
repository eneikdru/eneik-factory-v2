package com.eneik.factory.retrieval;

/**
 * Raised when a retrieval run id does not exist. Mapped to a 404-range
 * contract-conformant response by the inspection controller.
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
