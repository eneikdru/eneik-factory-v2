package com.eneik.factory.retrieval.inspection;

/** Raised when a run id has no recorded retrieval result. Mapped to HTTP 404. */
public class UnknownRunException extends RuntimeException {

    private final String runId;

    public UnknownRunException(String runId) {
        super("Unknown run id: " + runId);
        this.runId = runId;
    }

    public String getRunId() {
        return runId;
    }
}
