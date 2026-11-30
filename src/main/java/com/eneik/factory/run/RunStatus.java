package com.eneik.factory.run;

/**
 * Lifecycle of a run. Terminal values are {@link #COMPLETED}, {@link #FAILED} and
 * {@link #STALLED}; transitions out of a terminal value are rejected by the
 * persistence layer's compare-and-swap guard.
 */
public enum RunStatus {
    PENDING,
    RUNNING,
    FAILED,
    COMPLETED,
    STALLED;

    public boolean isTerminal() {
        return this == COMPLETED || this == FAILED || this == STALLED;
    }
}
