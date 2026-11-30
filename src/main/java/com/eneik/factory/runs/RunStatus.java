package com.eneik.factory.runs;

/**
 * Lifecycle of a persisted run. {@link #COMPLETED} and {@link #FAILED} are
 * terminal (absorbing) states: no transition may leave them.
 */
public enum RunStatus {
    RUNNING,
    COMPLETED,
    FAILED;

    public boolean isTerminal() {
        return this == COMPLETED || this == FAILED;
    }
}
