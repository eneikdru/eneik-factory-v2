package com.eneik.factory.orchestration;

/**
 * Lifecycle of a single stage within a run.
 *
 * <p>Terminal values are {@link #SUCCEEDED} and {@link #FAILED}. A stage that has
 * exhausted its retry budget becomes {@link #FAILED}; a stage that succeeded on any
 * attempt becomes {@link #SUCCEEDED}.</p>
 */
public enum StageStatus {
    PENDING,
    RUNNING,
    SUCCEEDED,
    FAILED;

    public boolean isTerminal() {
        return this == SUCCEEDED || this == FAILED;
    }
}
