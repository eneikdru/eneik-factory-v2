package com.eneik.factory.orchestration;

/**
 * Lifecycle of a single stage inside a run.
 *
 * <p>Terminal values are {@link #SUCCEEDED} and {@link #FAILED}. A stage in a
 * terminal state must never be transitioned again; the engine enforces this
 * with a typed {@link IllegalTransitionException}.</p>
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
