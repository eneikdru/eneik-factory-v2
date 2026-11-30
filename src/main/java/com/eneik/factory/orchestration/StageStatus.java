package com.eneik.factory.orchestration;

/**
 * Lifecycle of a single stage execution. Terminal values: SUCCEEDED, FAILED.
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
