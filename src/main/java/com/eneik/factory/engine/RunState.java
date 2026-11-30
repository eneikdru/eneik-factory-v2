package com.eneik.factory.engine;

/**
 * Lifecycle states of an orchestration run.
 *
 * <p>Terminal states are {@link #COMPLETED} and {@link #FAILED}. A run in a
 * terminal state must never be resurrected by a concurrent writer; the
 * persistence layer enforces this with a conditional (compare-and-set) update.
 */
public enum RunState {
    PENDING,
    RUNNING,
    RETRYING,
    COMPLETED,
    FAILED;

    public boolean isTerminal() {
        return this == COMPLETED || this == FAILED;
    }
}
