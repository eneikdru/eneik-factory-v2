package com.eneik.factory.run;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable record of one stage transition for a run.
 */
public record StageTransition(
        long id,
        String runId,
        String stage,
        StageOutcome outcome,
        long durationMs,
        Instant recordedAt) {

    public StageTransition {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(stage, "stage");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(recordedAt, "recordedAt");
        if (durationMs < 0) {
            throw new IllegalArgumentException("durationMs must be >= 0");
        }
    }
}
