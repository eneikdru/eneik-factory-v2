package com.eneik.factory.orchestration;

/**
 * Lifecycle of an orchestration run. Terminal values: COMPLETED, FAILED.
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
