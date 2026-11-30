package com.eneik.factory.orchestration;

import java.util.Objects;

/**
 * Diagnosable reason for a failed run (ADR-003 section 3).
 *
 * <p>Names the stage that exhausted its retry budget and the number of attempts made.
 */
public final class FailureReason {

    private final String stageName;
    private final int attemptCount;

    public FailureReason(String stageName, int attemptCount) {
        if (stageName == null || stageName.isEmpty()) {
            throw new IllegalArgumentException("stageName must not be empty");
        }
        if (attemptCount < 1) {
            throw new IllegalArgumentException("attemptCount must be >= 1");
        }
        this.stageName = stageName;
        this.attemptCount = attemptCount;
    }

    public String getStageName() {
        return stageName;
    }

    public int getAttemptCount() {
        return attemptCount;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof FailureReason)) {
            return false;
        }
        FailureReason that = (FailureReason) other;
        return attemptCount == that.attemptCount && stageName.equals(that.stageName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(stageName, attemptCount);
    }

    @Override
    public String toString() {
        return "stage '" + stageName + "' exhausted its retry budget after "
                + attemptCount + " attempt(s)";
    }
}
