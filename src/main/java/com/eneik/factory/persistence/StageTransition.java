package com.eneik.factory.persistence;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable record of one stage transition for a run.
 */
public final class StageTransition {

    private final String runId;
    private final String stage;
    private final StageOutcome outcome;
    private final long durationMs;
    private final Instant recordedAt;

    public StageTransition(String runId, String stage, StageOutcome outcome, long durationMs, Instant recordedAt) {
        this.runId = Objects.requireNonNull(runId, "runId");
        this.stage = Objects.requireNonNull(stage, "stage");
        this.outcome = Objects.requireNonNull(outcome, "outcome");
        if (durationMs < 0) {
            throw new IllegalArgumentException("durationMs must be >= 0");
        }
        this.durationMs = durationMs;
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

    public long durationMs() {
        return durationMs;
    }

    public Instant recordedAt() {
        return recordedAt;
    }
}
