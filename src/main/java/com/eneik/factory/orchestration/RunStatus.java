package com.eneik.factory.orchestration;

/**
 * Lifecycle status of an orchestration run.
 *
 * <p>Terminal values: {@link #COMPLETED}, {@link #FAILED}.
 */
public enum RunStatus {
    RUNNING,
    COMPLETED,
    FAILED;

    public boolean isTerminal() {
        return this == COMPLETED || this == FAILED;
    }
}
