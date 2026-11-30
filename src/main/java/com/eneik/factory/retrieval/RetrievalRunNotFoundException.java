package com.eneik.factory.retrieval;

/**
 * Raised when a retrieval inspection request names a run that does not exist.
 *
 * <p>Mapped to a 404-range contract-conformant response by the controller.
 * The message never contains run payload data, only the requested identifier.</p>
 */
public class RetrievalRunNotFoundException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String runId;

    public RetrievalRunNotFoundException(String runId) {
        super("Retrieval run not found: " + runId);
        this.runId = runId;
    }

    public String getRunId() {
        return runId;
    }
}
