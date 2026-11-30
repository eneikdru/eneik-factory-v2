package com.eneik.factory.orchestration;

/**
 * Result of a single stage execution attempt, as reported by a stage executor.
 */
public record StageOutcome(boolean succeeded, String failureReason) {

    public static StageOutcome success() {
        return new StageOutcome(true, null);
    }

    public static StageOutcome failure(String reason) {
        return new StageOutcome(false, reason == null ? "unspecified failure" : reason);
    }
}
