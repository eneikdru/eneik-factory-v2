package com.eneik.factory.persistence;

import java.time.Instant;
import java.util.Objects;

/** Immutable record of one stage transition of a run. */
public final class StageTransition {

    private final String runId;
    private final String stage;
    private final StageOutcome outcome;
    private final long durationMillis;
    private final long sequenceNo;
    private final Instant recordedAt;

    public StageTransition(String runId, String stage, StageOutcome outcome,
                           long durationMillis, long sequenceNo, Instant recordedAt) {
        this.runId = Objects.requireNonNull(runId, "runId");
        this.stage = Objects.requireNonNull(stage, "stage");
        this.outcome = Objects.requireNonNull(outcome, "outcome");
        if (durationMillis < 0) {
            throw new IllegalArgumentException("durationMillis must be >= 0");
        }
        this.durationMillis = durationMillis;
        this.sequenceNo = sequenceNo;
        this.recordedAt = Objects.requireNonNull(recordedAt, "recordedAt");
    }

    public String runId() {
        return runId;
    }

    public String stage() {
        return stage;
    }

    public StageOutcome outcome() {
        return outcome;
    }

    public long durationMillis() {
        return durationMillis;
    }

    public long sequenceNo() {
        return sequenceNo;
    }

    public Instant recordedAt() {
        return recordedAt;
    }
}
