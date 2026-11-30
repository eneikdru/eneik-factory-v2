package com.eneik.factory.retrieval.inspection;

import java.util.Objects;

/** One entry of the run history listing. */
public final class RunSummaryView {

    private final String runId;
    private final String status;
    private final long sequence;

    public RunSummaryView(String runId, String status, long sequence) {
        this.runId = Objects.requireNonNull(runId, "runId");
        this.status = Objects.requireNonNull(status, "status");
        this.sequence = sequence;
    }

    public String getRunId() {
        return runId;
    }

    public String getStatus() {
        return status;
    }

    public long getSequence() {
        return sequence;
    }
}
