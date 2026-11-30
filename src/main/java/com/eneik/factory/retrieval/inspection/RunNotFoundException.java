package com.eneik.factory.retrieval.inspection;

/**
 * Raised when an inspection request names a run id that does not exist.
 *
 * <p>Mapped to a 404-range, contract-conformant response by the controller. The message
 * never echoes internal storage details, only the requested run id.</p>
 */
public class RunNotFoundException extends RuntimeException {

    private final String runId;

    public RunNotFoundException(String runId) {
        super("Run not found: " + runId);
        this.runId = runId;
    }

    public String getRunId() {
        return runId;
    }
}
