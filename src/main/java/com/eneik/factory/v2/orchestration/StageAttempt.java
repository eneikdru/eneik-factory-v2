package com.eneik.factory.v2.orchestration;

import java.util.Objects;

/**
 * A single recorded attempt at executing a stage.
 *
 * <p>Every attempt is recorded, including failed ones, so a run can always be
 * diagnosed after the fact.
 */
public final class StageAttempt {

    private final String stageName;
    private final int attemptNumber;
    private final boolean succeeded;
    private final String failureReason;

    public StageAttempt(String stageName, int attemptNumber, boolean succeeded, String failureReason) {
        this.stageName = Objects.requireNonNull(stageName, "stageName must not be null");
        if (attemptNumber < 1) {
            throw new IllegalArgumentException("attemptNumber must be >= 1: " + attemptNumber);
        }
        this.attemptNumber = attemptNumber;
        this.succeeded = succeeded;
        this.failureReason = succeeded ? null : failureReason;
    }

    public String stageName() {
        return stageName;
    }

    public int attemptNumber() {
        return attemptNumber;
    }

    public boolean succeeded() {
        return succeeded;
    }

    public String failureReason() {
        return failureReason;
    }

    @Override
    public String toString() {
        return "StageAttempt{" + stageName + " #" + attemptNumber
                + (succeeded ? " ok" : " failed: " + failureReason) + "}";
    }
}
