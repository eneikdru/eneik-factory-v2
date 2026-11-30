package com.eneik.factory.orchestration;

/**
 * Lifecycle status of a single stage within a run.
 *
 * <p>Terminal values: {@link #SUCCEEDED}, {@link #FAILED}. A terminal stage
 * never transitions again; any attempt to do so is rejected by the engine.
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
