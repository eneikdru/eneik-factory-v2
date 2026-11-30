package com.eneik.factory.run;

/**
 * Lifecycle status of a run. Terminal values are {@link #FAILED} and {@link #COMPLETED}.
 */
public enum RunStatus {
    RUNNING,
    FAILED,
    COMPLETED;

    public boolean isTerminal() {
        return this == FAILED || this == COMPLETED;
    }
}
