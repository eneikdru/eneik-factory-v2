package com.eneik.factory.orchestration;

import java.util.Objects;

/**
 * Immutable record of one attempt at executing a stage.
 *
 * <p>Attempt numbers are 1-based and strictly increasing per stage.</p>
 */
public final class StageAttempt {

    private final int attemptNumber;
    private final boolean succeeded;
    private final String failureReason;

    private StageAttempt(int attemptNumber, boolean succeeded, String failureReason) {
        this.attemptNumber = attemptNumber;
        this.succeeded = succeeded;
        this.failureReason = failureReason;
    }

    public static StageAttempt success(int attemptNumber) {
        return new StageAttempt(attemptNumber, true, null);
    }

    public static StageAttempt failure(int attemptNumber, String failureReason) {
        Objects.requireNonNull(failureReason, "failureReason");
        return new StageAttempt(attemptNumber, false, failureReason);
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
