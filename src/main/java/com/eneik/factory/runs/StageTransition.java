package com.eneik.factory.runs;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Immutable record of one stage completing within a run. */
public record StageTransition(
        long id,
        UUID runId,
        String stage,
        StageOutcome outcome,
        long durationMillis,
        Instant recordedAt) {

    public StageTransition {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(stage, "stage");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(recordedAt, "recordedAt");
        if (durationMillis < 0) {
            throw new IllegalArgumentException("durationMillis must be >= 0");
        }
    }
}
