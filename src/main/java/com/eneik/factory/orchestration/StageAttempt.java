package com.eneik.factory.orchestration;

import java.util.Objects;

/**
 * Immutable record of a single stage attempt.
 *
 * <p>Every attempt is recorded, including failed attempts that are later retried,
 * so a run's history is fully diagnosable.</p>
 */
public final class StageAttempt {

    private final int attemptNumber;
    private final boolean succeeded;
    private final String failureReason;

    public StageAttempt(int attemptNumber, boolean succeeded, String failureReason) {
        if (attemptNumber < 1) {
            throw new IllegalArgumentException("attemptNumber must be >= 1");
        }
        this.attemptNumber = attemptNumber;
        this.succeeded = succeeded;
        this.failureReason = succeeded ? null : Objects.requireNonNull(failureReason, "failureReason");
    }

    public int getAttemptNumber() {
        return attemptNumber;
    }

    public boolean isSucceeded() {
        return succeeded;
    }

    public String getFailureReason() {
        return failureReason;
    }
}
