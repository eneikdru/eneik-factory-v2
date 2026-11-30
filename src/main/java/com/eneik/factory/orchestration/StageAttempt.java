package com.eneik.factory.orchestration;

/**
 * One recorded attempt at executing a stage. Immutable.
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
        this.failureReason = succeeded ? null : failureReason;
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
