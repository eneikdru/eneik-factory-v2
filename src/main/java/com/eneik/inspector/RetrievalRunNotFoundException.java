package com.eneik.inspector;

/**
 * Raised when a retrieval run id is not known to the store.
 *
 * <p>Mapped to a 404-range contract-conformant response by
 * {@link RetrievalInspectionController}. Never swallowed.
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
