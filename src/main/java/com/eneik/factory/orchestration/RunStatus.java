package com.eneik.factory.orchestration;

/**
 * Lifecycle of an orchestration run.
 *
 * <p>Terminal values are {@link #COMPLETED} and {@link #FAILED}. A run never hangs:
 * every accepted transition either advances toward a terminal value or is rejected.</p>
 */
public enum RunStatus {
    PENDING,
    RUNNING,
    COMPLETED,
    FAILED;

    public boolean isTerminal() {
        return this == COMPLETED || this == FAILED;
    }
}
