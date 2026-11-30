package com.eneik.factory.persistence;

/**
 * Lifecycle states of a persisted run.
 *
 * <p>STALLED is terminal for the purposes of resume: a stalled run is reported as failed with a
 * stall reason and is never silently resumed.
 */
public enum RunStatus {
    RUNNING,
    COMPLETED,
    FAILED,
    STALLED
}
