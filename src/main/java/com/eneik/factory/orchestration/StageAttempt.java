package com.eneik.factory.orchestration;

import java.time.Instant;
import java.util.Objects;

/**
 * One recorded try of a stage execution. Every try is recorded, including the successful one.
 */
public final class StageAttempt {

    private final String id;
    private final int attemptNumber;
    private final AttemptOutcome outcome;
    private final String detail;
    private final Instant recordedAt;

    public StageAttempt(String id, int attemptNumber, AttemptOutcome outcome, String detail, Instant recordedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.attemptNumber = attemptNumber;
        this.outcome = Objects.requireNonNull(outcome, "outcome");
        this.detail = detail;
        this.recordedAt = Objects.requireNonNull(recordedAt, "recordedAt");
    }

    public String getId() {
        return id;
    }

    public int getAttemptNumber() {
        return attemptNumber;
    }

    public AttemptOutcome getOutcome() {
        return outcome;
    }

    public String getDetail() {
        return detail;
    }

    public Instant getRecordedAt() {
        return recordedAt;
    }
}
