package com.eneik.factory.data;

import java.time.Instant;
import java.util.Objects;

/** Immutable record of a single stage transition of a run. */
public final class RunStageTransition {

    public enum Outcome {
        SUCCEEDED,
        FAILED,
        STALLED
    }

    private final long id;
    private final String runId;
    private final String stage;
    private final Outcome outcome;
    private final long durationMillis;
    private final long sequenceNo;
    private final Instant recordedAt;

    public RunStageTransition(
            long id,
            String runId,
            String stage,
            Outcome outcome,
            long durationMillis,
            long sequenceNo,
            Instant recordedAt) {
        this.id = id;
        this.runId = Objects.requireNonNull(runId, "runId");
        this.stage = Objects.requireNonNull(stage, "stage");
        this.outcome = Objects.requireNonNull(outcome, "outcome");
        if (durationMillis < 0) {
            throw new IllegalArgumentException("durationMillis must be >= 0");
        }
        if (sequenceNo < 0) {
            throw new IllegalArgumentException("sequenceNo must be >= 0");
        }
        this.durationMillis = durationMillis;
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

    public Outcome outcome() {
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
