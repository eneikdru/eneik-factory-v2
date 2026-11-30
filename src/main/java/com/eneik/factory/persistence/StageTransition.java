package com.eneik.factory.persistence;

import java.time.Instant;
import java.util.Objects;

/** One immutable entry of a run's stage-transition history. */
public final class StageTransition {

    private final long id;
    private final String runId;
    private final String stage;
    private final StageOutcome outcome;
    private final long durationMs;
    private final int sequenceNo;
    private final Instant recordedAt;

    public StageTransition(
            long id,
            String runId,
            String stage,
            StageOutcome outcome,
            long durationMs,
            int sequenceNo,
            Instant recordedAt) {
        this.id = id;
        this.runId = Objects.requireNonNull(runId, "runId");
        this.stage = Objects.requireNonNull(stage, "stage");
        this.outcome = Objects.requireNonNull(outcome, "outcome");
        if (durationMs < 0) {
            throw new IllegalArgumentException("durationMs must be >= 0");
        }
        this.durationMs = durationMs;
        this.sequenceNo = sequenceNo;
        this.recordedAt = Objects.requireNonNull(recordedAt, "recordedAt");
    }

    public long id() {
        return id;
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

    public long durationMs() {
        return durationMs;
    }

    public int sequenceNo() {
        return sequenceNo;
    }

    public Instant recordedAt() {
        return recordedAt;
    }
}
