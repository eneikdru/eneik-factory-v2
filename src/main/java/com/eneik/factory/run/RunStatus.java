package com.eneik.factory.run;

/**
 * Lifecycle of a single orchestration run.
 *
 * <p>COMPLETED and FAILED are absorbing states: once a run reaches either,
 * no further transition may be recorded for it.</p>
 */
public enum RunStatus {
    RUNNING,
    COMPLETED,
    FAILED
}
