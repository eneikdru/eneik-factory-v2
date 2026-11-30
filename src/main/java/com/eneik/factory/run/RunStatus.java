package com.eneik.factory.run;

/**
 * Lifecycle status of a run. RUNNING is the only non-terminal state;
 * COMPLETED, FAILED and STALLED are terminal.
 */
public enum RunStatus {
    RUNNING,
    COMPLETED,
    FAILED,
    STALLED
}
