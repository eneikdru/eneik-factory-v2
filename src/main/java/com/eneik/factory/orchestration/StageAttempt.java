package com.eneik.factory.orchestration;

import java.util.Objects;

/**
 * Immutable record of a single attempt to execute a stage.
 *
 * <p>Every attempt is recorded, including failed ones, so a run that fails
 * twice and then succeeds retains both failed attempts plus the successful
 * one.
 */
public final class StageAttempt {

    private final int attemptNumber;
    private final boolean success;
    private final String failureReason;

    public StageAttempt(int attemptNumber, boolean success, String failureReason) {
        if (attemptNumber < 1) {
            throw new IllegalArgumentException("attemptNumber must be >= 1");
        }
        this.attemptNumber = attemptNumber;
        this.success = success;
        this.failureReason = failureReason;
    }

    public int getAttemptNumber() {
        return attemptNumber;
    }

    public boolean isSuccess() {
        return success;
    }

    public String getFailureReason() {
        return failureReason;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof StageAttempt)) {
            return false;
        }
        StageAttempt other = (StageAttempt) o;
        return attemptNumber == other.attemptNumber
                && success == other.success
                && Objects.equals(failureReason, other.failureReason);
    }

    @Override
    public int hashCode() {
        return Objects.hash(attemptNumber, success, failureReason);
    }

    @Override
    public String toString() {
        return "StageAttempt{" + attemptNumber + ", success=" + success
                + ", failureReason='" + failureReason + "'}";
    }
}
