package com.eneik.factory.orchestration;

import java.util.Objects;

/**
 * Immutable record of a single stage attempt (ADR-003 section 2).
 */
public final class StageAttempt {

    private final String stageName;
    private final int attemptNumber;
    private final boolean succeeded;

    public StageAttempt(String stageName, int attemptNumber, boolean succeeded) {
        if (stageName == null || stageName.isEmpty()) {
            throw new IllegalArgumentException("stageName must not be empty");
        }
        if (attemptNumber < 1) {
            throw new IllegalArgumentException("attemptNumber must be >= 1");
        }
        this.stageName = stageName;
        this.attemptNumber = attemptNumber;
        this.succeeded = succeeded;
    }

    public String getStageName() {
        return stageName;
    }

    public int getAttemptNumber() {
        return attemptNumber;
    }

    public boolean isSucceeded() {
        return succeeded;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof StageAttempt)) {
            return false;
        }
        StageAttempt that = (StageAttempt) other;
        return attemptNumber == that.attemptNumber
                && succeeded == that.succeeded
                && stageName.equals(that.stageName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(stageName, attemptNumber, succeeded);
    }

    @Override
    public String toString() {
        return "StageAttempt{" + stageName + "#" + attemptNumber + ", succeeded=" + succeeded + '}';
    }
}
