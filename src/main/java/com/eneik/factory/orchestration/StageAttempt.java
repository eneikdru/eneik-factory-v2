package com.eneik.factory.orchestration;

/**
 * One recorded attempt at executing a stage. Attempt numbers are 1-based.
 */
public record StageAttempt(String stageName, int attemptNumber, boolean succeeded, String failureReason) {

    public StageAttempt {
        if (stageName == null || stageName.isBlank()) {
            throw new IllegalArgumentException("stageName must not be blank");
        }
        if (attemptNumber < 1) {
            throw new IllegalArgumentException("attemptNumber must be >= 1");
        }
    }
}
