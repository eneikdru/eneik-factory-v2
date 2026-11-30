package com.eneik.factory.orchestration;

/**
 * Lifecycle states of a single stage inside a run.
 *
 * <p>Terminal states are absorbing. {@link #SUCCEEDED} and {@link #EXHAUSTED}
 * may not be left; a stage that has exhausted its retry budget can never be
 * resurrected into {@link #RUNNING}.
 */
public enum StageState {
    PENDING,
    RUNNING,
    SUCCEEDED,
    EXHAUSTED;

    public boolean isTerminal() {
        return this == SUCCEEDED || this == EXHAUSTED;
    }
}
