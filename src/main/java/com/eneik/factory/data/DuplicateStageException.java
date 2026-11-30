package com.eneik.factory.data;

/** Raised when a stage transition is recorded twice for the same run. */
public class DuplicateStageException extends RuntimeException {

    private final String runId;
    private final String stage;

    public DuplicateStageException(String runId, String stage) {
        super("stage '" + stage + "' already recorded for run '" + runId + "'");
        this.runId = runId;
        this.stage = stage;
    }

    public String runId() {
        return runId;
    }

    public String stage() {
        return stage;
    }
}
